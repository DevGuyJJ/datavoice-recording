package com.datavoice.recording;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datavoice.support.AbstractIntegrationTest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

class RecordingApiTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired RecordingEventService service;

    @BeforeEach
    void clean() {
        jdbc.update("TRUNCATE recording_transcript, recording_session, processed_event, location_ping CASCADE");
    }

    @Test
    void unauthenticated_is401() throws Exception {
        mvc.perform(get("/api/recordings")).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPassword_is401() throws Exception {
        mvc.perform(get("/api/recordings").with(httpBasic("analyst", "nope"))).andExpect(status().isUnauthorized());
    }

    @Test
    void analyst_canSearchAndDownload_butNotTranscribe() throws Exception {
        service.handle(new RecordingEvent("RecordingStarted", "e1", "c1", "dev-42", Instant.parse("2026-03-01T10:15:30Z")));
        service.handle(new RecordingEvent("RecordingStopped", "e2", "c1", "dev-42", Instant.parse("2026-03-01T10:22:10Z")));

        mvc.perform(get("/api/recordings").param("deviceId", "dev-42")
                        .param("from", "2026-03-01T00:00:00Z").param("to", "2026-03-02T00:00:00Z")
                        .with(httpBasic("analyst", "analyst-test-pw")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].callId").value("c1"))
                .andExpect(jsonPath("$[0].durationMs").value(400000))
                .andExpect(jsonPath("$[0].filePath").doesNotExist());

        UUID id = jdbc.queryForObject("SELECT id FROM recording_session WHERE call_id = 'c1'", UUID.class);
        mvc.perform(get("/api/recordings/{id}/download", id).with(httpBasic("analyst", "analyst-test-pw")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string(HttpHeaders.CONTENT_TYPE, "audio/wav"));

        mvc.perform(post("/api/recordings/{id}/transcribe", id).with(httpBasic("analyst", "analyst-test-pw")))
                .andExpect(status().isForbidden());
    }

    @Test
    void downloadOfUnfinishedRecording_is409() throws Exception {
        service.handle(new RecordingEvent("RecordingStarted", "e1", "c1", "dev-42", Instant.parse("2026-03-01T10:15:30Z")));
        UUID id = jdbc.queryForObject("SELECT id FROM recording_session WHERE call_id = 'c1'", UUID.class);
        mvc.perform(get("/api/recordings/{id}/download", id).with(httpBasic("admin", "admin-test-pw")))
                .andExpect(status().isConflict());
    }

    @Test
    void transcribeWithoutTrustedCa_is502() throws Exception {
        // Nothing listens on the stub port in tests, so this proves the failure is mapped, not leaked as a 500.
        service.handle(new RecordingEvent("RecordingStarted", "e1", "c1", "dev-42", Instant.parse("2026-03-01T10:15:30Z")));
        service.handle(new RecordingEvent("RecordingStopped", "e2", "c1", "dev-42", Instant.parse("2026-03-01T10:22:10Z")));
        UUID id = jdbc.queryForObject("SELECT id FROM recording_session WHERE call_id = 'c1'", UUID.class);
        mvc.perform(post("/api/recordings/{id}/transcribe", id).with(httpBasic("admin", "admin-test-pw"))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadGateway());
    }
}
