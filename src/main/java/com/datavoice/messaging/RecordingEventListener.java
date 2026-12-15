package com.datavoice.messaging;

import com.datavoice.config.MessagingProperties;
import com.datavoice.recording.InvalidEventException;
import com.datavoice.recording.RecordingEvent;
import com.datavoice.recording.RecordingEventService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Manual-ack consumer. The message is acked only after the DB transaction has committed
 * (or after it has been safely republished to the retry queue / DLQ).
 */
@Component
public class RecordingEventListener {

    static final String ATTEMPTS_HEADER = "x-attempts";
    static final String ERROR_HEADER = "x-error";

    private static final Logger log = LoggerFactory.getLogger(RecordingEventListener.class);

    private final RecordingEventService service;
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final MessagingProperties props;

    public RecordingEventListener(RecordingEventService service, RabbitTemplate rabbit,
                                  ObjectMapper mapper, MessagingProperties props) {
        this.service = service;
        this.rabbit = rabbit;
        this.mapper = mapper;
        this.props = props;
    }

    @RabbitListener(queues = Topology.QUEUE)
    public void onMessage(Message message, Channel channel) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            try {
                service.handle(parse(message));
            } catch (MalformedEventException | InvalidEventException e) {
                // Retrying cannot help: park it for a human.
                log.warn("Dead-lettering unprocessable event: {}", e.getMessage());
                deadLetter(message, e);
            } catch (Exception e) {
                // Possibly transient (DB down, ordering conflict, race): retry a few times, then DLQ.
                int attempt = attempts(message) + 1;
                if (attempt >= props.maxAttempts()) {
                    log.error("Giving up after {} attempts, dead-lettering: {}", attempt, e.toString());
                    deadLetter(message, e);
                } else {
                    log.warn("Attempt {} failed ({}); scheduling retry", attempt, e.toString());
                    retry(message, attempt);
                }
            }
            channel.basicAck(tag, false);
        } catch (Exception publishFailure) {
            // We could not even park the message: put it back on the queue untouched.
            log.error("Could not retry/dead-letter message; requeueing", publishFailure);
            channel.basicNack(tag, false, true);
        }
    }

    private RecordingEvent parse(Message message) {
        try {
            return mapper.readValue(message.getBody(), RecordingEvent.class);
        } catch (IOException e) {
            throw new MalformedEventException("Unparseable JSON body", e);
        }
    }

    private static int attempts(Message message) {
        Object header = message.getMessageProperties().getHeader(ATTEMPTS_HEADER);
        return header instanceof Number n ? n.intValue() : 0;
    }

    private void retry(Message original, int attempt) {
        rabbit.send(Topology.EXCHANGE, Topology.RETRY_KEY,
                copy(original, Map.of(ATTEMPTS_HEADER, attempt)));
    }

    private void deadLetter(Message original, Exception cause) {
        String error = String.valueOf(cause.getMessage());
        rabbit.send(Topology.DLX, Topology.DEAD_KEY,
                copy(original, Map.of(ERROR_HEADER, error.substring(0, Math.min(error.length(), 500)))));
    }

    private static Message copy(Message original, Map<String, Object> extraHeaders) {
        MessageProperties src = original.getMessageProperties();
        MessageProperties p = new MessageProperties();
        p.setContentType(src.getContentType());
        p.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        src.getHeaders().forEach((k, v) -> {
            if (!k.startsWith("x-death") && !k.startsWith("x-first-death") && !k.startsWith("x-last-death")) {
                p.setHeader(k, v);
            }
        });
        extraHeaders.forEach(p::setHeader);
        return new Message(original.getBody(), p);
    }
}
