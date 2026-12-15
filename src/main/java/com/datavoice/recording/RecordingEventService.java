package com.datavoice.recording;

import com.datavoice.recording.RecordingRepository.Session;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies start/stop events. One transaction per event covers: idempotency marker, session row,
 * and file side effects (cleaned up on rollback).
 *
 * Duplicates:      event_id is the primary key of processed_event -> second delivery is a no-op.
 * Re-sent events:  a different event_id for the same call is ignored once the session has that state.
 * Out of order:    a Stop with no session creates a STOP_PENDING row; the late Start completes it.
 * Overlaps:        UNIQUE(call_id) + a GiST exclusion constraint per device; a violation makes the
 *                  listener retry (the earlier session's Stop may simply not have arrived yet).
 */
@Service
public class RecordingEventService {

    public static final String STARTED = "RecordingStarted";
    public static final String STOPPED = "RecordingStopped";

    private static final Logger log = LoggerFactory.getLogger(RecordingEventService.class);

    private final RecordingRepository repo;
    private final RecordingFiles files;

    public RecordingEventService(RecordingRepository repo, RecordingFiles files) {
        this.repo = repo;
        this.files = files;
    }

    @Transactional
    public void handle(RecordingEvent e) {
        validate(e);
        if (!repo.markEventProcessed(e.eventId())) {
            log.info("Duplicate event {} ignored", e.eventId());
            return;
        }
        switch (e.type()) {
            case STARTED -> onStart(e);
            case STOPPED -> onStop(e);
            default -> throw new InvalidEventException("Unknown event type: " + e.type());
        }
    }

    private void onStart(RecordingEvent e) {
        Optional<Session> existing = repo.lockByCallId(e.callId());

        if (existing.isEmpty()) {
            UUID id = UUID.randomUUID();
            String path = files.createPartFile(id);
            repo.insertStarted(id, e.callId(), e.deviceId(), e.timestamp(), path);
            log.info("Recording {} started for call {} on {}", id, e.callId(), e.deviceId());
            return;
        }

        Session s = existing.get();
        requireSameDevice(s, e);
        if (STATUS_STOP_PENDING.equals(s.status())) {
            // The stop got here first: finish the session now.
            long durationMs = durationMs(e.timestamp(), s.stoppedAt(), e);
            String path = files.fileNameFor(s.id());
            repo.completePending(s.id(), e.timestamp(), durationMs, path);
            files.writeFinal(path, durationMs);
            log.info("Late start for call {} completed pending session {}", e.callId(), s.id());
        } else {
            log.info("Start for call {} ignored: session already {}", e.callId(), s.status());
        }
    }

    private void onStop(RecordingEvent e) {
        Optional<Session> existing = repo.lockByCallId(e.callId());

        if (existing.isEmpty()) {
            repo.insertStopPending(UUID.randomUUID(), e.callId(), e.deviceId(), e.timestamp());
            log.info("Stop for call {} arrived before its start; parked as STOP_PENDING", e.callId());
            return;
        }

        Session s = existing.get();
        requireSameDevice(s, e);
        if (STATUS_STARTED.equals(s.status())) {
            long durationMs = durationMs(s.startedAt(), e.timestamp(), e);
            repo.markStopped(s.id(), e.timestamp(), durationMs);
            files.finalizeExisting(s.filePath(), durationMs);   // last step: only commit can fail after this
            log.info("Recording {} stopped after {} ms", s.id(), durationMs);
        } else {
            log.info("Stop for call {} ignored: session already {}", e.callId(), s.status());
        }
    }

    private static final String STATUS_STARTED = "STARTED";
    private static final String STATUS_STOP_PENDING = "STOP_PENDING";

    private static long durationMs(java.time.Instant start, java.time.Instant stop, RecordingEvent e) {
        if (stop.isBefore(start)) {
            throw new InvalidEventException("Stop (" + stop + ") is before start (" + start
                    + ") for call " + e.callId());
        }
        return Duration.between(start, stop).toMillis();
    }

    private static void requireSameDevice(Session s, RecordingEvent e) {
        if (!s.deviceId().equals(e.deviceId())) {
            throw new InvalidEventException("Call " + e.callId() + " belongs to device " + s.deviceId()
                    + " but event reports " + e.deviceId());
        }
    }

    private static void validate(RecordingEvent e) {
        if (e == null || blank(e.type()) || blank(e.eventId()) || blank(e.callId())
                || blank(e.deviceId()) || e.timestamp() == null) {
            throw new InvalidEventException("Event is missing type, event_id, call_id, device_id or timestamp");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
