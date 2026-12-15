package com.datavoice.recording;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class RecordingRepository {

    /** Full row, including the internal file path. Never serialised to clients. */
    public record Session(UUID id, String callId, String deviceId, Instant startedAt, Instant stoppedAt,
                          Long durationMs, String status, String filePath) {
    }

    private static final String COLS =
            "id, call_id, device_id, started_at, stopped_at, duration_ms, status, file_path";

    private static final RowMapper<Session> SESSION = (rs, i) -> new Session(
            rs.getObject("id", UUID.class), rs.getString("call_id"), rs.getString("device_id"),
            instant(rs, "started_at"), instant(rs, "stopped_at"), rs.getObject("duration_ms", Long.class),
            rs.getString("status"), rs.getString("file_path"));

    private static final RowMapper<RecordingView> VIEW = (rs, i) -> new RecordingView(
            rs.getObject("id", UUID.class), rs.getString("call_id"), rs.getString("device_id"),
            instant(rs, "started_at"), instant(rs, "stopped_at"), rs.getObject("duration_ms", Long.class),
            rs.getString("status"), rs.getBoolean("has_transcript"));

    private final JdbcTemplate jdbc;

    public RecordingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------- events

    /** @return false if this event id was already processed (duplicate delivery). */
    public boolean markEventProcessed(String eventId) {
        return jdbc.update("INSERT INTO processed_event(event_id) VALUES (?) ON CONFLICT (event_id) DO NOTHING",
                eventId) == 1;
    }

    /** Row lock so concurrent handlers for the same call are serialised. */
    public Optional<Session> lockByCallId(String callId) {
        return jdbc.query("SELECT " + COLS + " FROM recording_session WHERE call_id = ? FOR UPDATE",
                SESSION, callId).stream().findFirst();
    }

    public void insertStarted(UUID id, String callId, String deviceId, Instant startedAt, String filePath) {
        jdbc.update("INSERT INTO recording_session(id, call_id, device_id, started_at, status, file_path) "
                        + "VALUES (?, ?, ?, ?, 'STARTED', ?)",
                id, callId, deviceId, Timestamp.from(startedAt), filePath);
    }

    public void insertStopPending(UUID id, String callId, String deviceId, Instant stoppedAt) {
        jdbc.update("INSERT INTO recording_session(id, call_id, device_id, stopped_at, status) "
                        + "VALUES (?, ?, ?, ?, 'STOP_PENDING')",
                id, callId, deviceId, Timestamp.from(stoppedAt));
    }

    /** Late start for a session whose stop was already recorded. */
    public void completePending(UUID id, Instant startedAt, long durationMs, String filePath) {
        jdbc.update("UPDATE recording_session SET started_at = ?, duration_ms = ?, file_path = ?, "
                        + "status = 'STOPPED', updated_at = now() WHERE id = ?",
                Timestamp.from(startedAt), durationMs, filePath, id);
    }

    public void markStopped(UUID id, Instant stoppedAt, long durationMs) {
        jdbc.update("UPDATE recording_session SET stopped_at = ?, duration_ms = ?, status = 'STOPPED', "
                        + "updated_at = now() WHERE id = ?",
                Timestamp.from(stoppedAt), durationMs, id);
    }

    // ---------------------------------------------------------------- API

    public Optional<Session> findById(UUID id) {
        return jdbc.query("SELECT " + COLS + " FROM recording_session WHERE id = ?", SESSION, id)
                .stream().findFirst();
    }

    /** Filters: device and start-time range only. Pending (start-less) rows are never listed. */
    public List<RecordingView> search(String deviceId, Instant from, Instant to, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "SELECT r.id, r.call_id, r.device_id, r.started_at, r.stopped_at, r.duration_ms, r.status, "
                        + "EXISTS (SELECT 1 FROM recording_transcript t WHERE t.recording_id = r.id) AS has_transcript "
                        + "FROM recording_session r WHERE r.started_at IS NOT NULL");
        List<Object> args = new ArrayList<>();
        if (deviceId != null && !deviceId.isBlank()) {
            sql.append(" AND r.device_id = ?");
            args.add(deviceId);
        }
        if (from != null) {
            sql.append(" AND r.started_at >= ?");
            args.add(Timestamp.from(from));
        }
        if (to != null) {
            sql.append(" AND r.started_at <= ?");
            args.add(Timestamp.from(to));
        }
        sql.append(" ORDER BY r.started_at DESC LIMIT ? OFFSET ?");
        args.add(limit);
        args.add(offset);
        return jdbc.query(sql.toString(), VIEW, args.toArray());
    }

    // --------------------------------------------------------- transcripts

    public Optional<String> findTranscript(UUID recordingId) {
        return jdbc.query("SELECT content FROM recording_transcript WHERE recording_id = ?",
                (rs, i) -> rs.getString(1), recordingId).stream().findFirst();
    }

    public void saveTranscript(UUID recordingId, String content) {
        jdbc.update("INSERT INTO recording_transcript(recording_id, content) VALUES (?, ?) "
                + "ON CONFLICT (recording_id) DO UPDATE SET content = EXCLUDED.content, created_at = now()",
                recordingId, content);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
