package com.datavoice.recording;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.datavoice.support.AbstractIntegrationTest;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class RecordingEventServiceTest extends AbstractIntegrationTest {

    @Autowired RecordingEventService service;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("TRUNCATE recording_transcript, recording_session, processed_event, location_ping CASCADE");
    }

    private static RecordingEvent ev(String type, String eventId, String call, String device, String ts) {
        return new RecordingEvent(type, eventId, call, device, Instant.parse(ts));
    }

    private Map<String, Object> row(String call) {
        return jdbc.queryForMap("SELECT * FROM recording_session WHERE call_id = ?", call);
    }

    @Test
    void startThenStop_setsDurationAndFinalisesFile() throws Exception {
        service.handle(ev("RecordingStarted", "e1", "c1", "dev-42", "2026-03-01T10:15:30Z"));
        assertThat(row("c1").get("status")).isEqualTo("STARTED");
        String path = (String) row("c1").get("file_path");
        assertThat(Files.exists(STORAGE.resolve(path + ".part"))).isTrue();

        service.handle(ev("RecordingStopped", "e2", "c1", "dev-42", "2026-03-01T10:22:10Z"));
        Map<String, Object> r = row("c1");
        assertThat(r.get("status")).isEqualTo("STOPPED");
        assertThat(r.get("duration_ms")).isEqualTo(400_000L);
        assertThat(Files.exists(STORAGE.resolve(path))).isTrue();
        assertThat(Files.exists(STORAGE.resolve(path + ".part"))).isFalse();
    }

    @Test
    void duplicateEventId_isIgnored() {
        RecordingEvent start = ev("RecordingStarted", "e1", "c1", "dev-42", "2026-03-01T10:15:30Z");
        service.handle(start);
        service.handle(start);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recording_session", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_event", Integer.class)).isEqualTo(1);
    }

    @Test
    void resentStartWithNewEventId_doesNotCreateSecondSession() {
        service.handle(ev("RecordingStarted", "e1", "c1", "dev-42", "2026-03-01T10:15:30Z"));
        service.handle(ev("RecordingStarted", "e9", "c1", "dev-42", "2026-03-01T10:15:31Z"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recording_session", Integer.class)).isEqualTo(1);
        assertThat(row("c1").get("started_at")).isEqualTo(
                java.sql.Timestamp.from(Instant.parse("2026-03-01T10:15:30Z")));
    }

    @Test
    void stopBeforeStart_isParkedThenCompletedByLateStart() throws Exception {
        service.handle(ev("RecordingStopped", "e2", "c1", "dev-42", "2026-03-01T10:22:10Z"));
        assertThat(row("c1").get("status")).isEqualTo("STOP_PENDING");

        service.handle(ev("RecordingStarted", "e1", "c1", "dev-42", "2026-03-01T10:15:30Z"));
        Map<String, Object> r = row("c1");
        assertThat(r.get("status")).isEqualTo("STOPPED");
        assertThat(r.get("duration_ms")).isEqualTo(400_000L);
        assertThat(Files.exists(STORAGE.resolve((String) r.get("file_path")))).isTrue();
    }

    @Test
    void stopEarlierThanStart_isRejectedAndNotMarkedProcessed() {
        service.handle(ev("RecordingStarted", "e1", "c1", "dev-42", "2026-03-01T10:15:30Z"));
        assertThatThrownBy(() ->
                service.handle(ev("RecordingStopped", "e2", "c1", "dev-42", "2026-03-01T10:00:00Z")))
                .isInstanceOf(InvalidEventException.class);
        assertThat(row("c1").get("status")).isEqualTo("STARTED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_event WHERE event_id = 'e2'",
                Integer.class)).isZero();
    }

    @Test
    void overlappingSessionOnSameDevice_isRejectedByConstraint() {
        service.handle(ev("RecordingStarted", "e1", "c1", "dev-42", "2026-03-01T10:15:30Z"));
        assertThatThrownBy(() ->
                service.handle(ev("RecordingStarted", "e3", "c2", "dev-42", "2026-03-01T10:16:00Z")))
                .isInstanceOf(DataIntegrityViolationException.class);
        // a different device is fine
        service.handle(ev("RecordingStarted", "e4", "c3", "dev-43", "2026-03-01T10:16:00Z"));
    }

    @Test
    void sequentialSessionsOnSameDevice_areAllowed() {
        service.handle(ev("RecordingStarted", "e1", "c1", "dev-42", "2026-03-01T10:00:00Z"));
        service.handle(ev("RecordingStopped", "e2", "c1", "dev-42", "2026-03-01T10:05:00Z"));
        service.handle(ev("RecordingStarted", "e3", "c2", "dev-42", "2026-03-01T10:10:00Z"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recording_session", Integer.class)).isEqualTo(2);
    }
}
