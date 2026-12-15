package com.datavoice.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Durable topology:
 *
 *   recording.exchange --recording.events--> recording.events  (main queue)
 *        ^                                        | nack / reject
 *        |                                        v
 *        +-- TTL expiry -- recording.events.retry   recording.dlx --dead--> recording.events.dlq
 *
 * The listener republishes failed messages to the retry queue (attempt counter in a header);
 * after the last attempt, or for poison messages, they go to the DLQ.
 */
@Configuration
public class RabbitConfig {

    @Value("${datavoice.rabbit.retry-delay-ms:5000}")
    private int retryDelayMs;

    @Bean
    DirectExchange recordingExchange() {
        return new DirectExchange(Topology.EXCHANGE, true, false);
    }

    @Bean
    DirectExchange deadLetterExchange() {
        return new DirectExchange(Topology.DLX, true, false);
    }

    @Bean
    Queue recordingQueue() {
        return QueueBuilder.durable(Topology.QUEUE)
                .deadLetterExchange(Topology.DLX)
                .deadLetterRoutingKey(Topology.DEAD_KEY)
                .build();
    }

    @Bean
    Queue retryQueue() {
        return QueueBuilder.durable(Topology.RETRY_QUEUE)
                .ttl(retryDelayMs)
                .deadLetterExchange(Topology.EXCHANGE)
                .deadLetterRoutingKey(Topology.ROUTING_KEY)
                .build();
    }

    @Bean
    Queue deadLetterQueue() {
        return QueueBuilder.durable(Topology.DLQ).build();
    }

    @Bean
    Binding recordingBinding() {
        return BindingBuilder.bind(recordingQueue()).to(recordingExchange()).with(Topology.ROUTING_KEY);
    }

    @Bean
    Binding retryBinding() {
        return BindingBuilder.bind(retryQueue()).to(recordingExchange()).with(Topology.RETRY_KEY);
    }

    @Bean
    Binding deadLetterBinding() {
        return BindingBuilder.bind(deadLetterQueue()).to(deadLetterExchange()).with(Topology.DEAD_KEY);
    }
}
