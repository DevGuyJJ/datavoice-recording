package com.datavoice.location;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datavoice.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

class LocationApiTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final RequestPostProcessor admin = httpBasic("admin", "admin-test-pw");
    private final RequestPostProcessor analyst = httpBasic("analyst", "analyst-test-pw");

    @BeforeEach
    void clean() {
        jdbc.update("TRUNCATE location_ping");
    }

    private void ping(String ts, double lat, double lon) throws Exception {
        mvc.perform(post("/api/locations").with(admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"device_id\":\"dev-42\",\"timestamp\":\"" + ts + "\",\"lat\":" + lat + ",\"lon\":" + lon + "}"));
    }

    @Test
    void lastKnownAndOrderedRange_evenWhenPingsArriveOutOfOrder() throws Exception {
        ping("2026-03-01T10:16:05Z", -33.9360, 18.8610);
        ping("2026-03-01T10:15:05Z", -33.9300, 18.8600);   // older, arrives later
        ping("2026-03-01T10:17:05Z", -33.9400, 18.8620);

        mvc.perform(get("/api/devices/dev-42/location/last").with(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lat").value(-33.94))
                .andExpect(jsonPath("$.lon").value(18.862));

        mvc.perform(get("/api/devices/dev-42/locations").param("from", "2026-03-01T10:00:00Z")
                        .param("to", "2026-03-01T11:00:00Z").with(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].timestamp").value("2026-03-01T10:15:05Z"))
                .andExpect(jsonPath("$[2].timestamp").value("2026-03-01T10:17:05Z"));
    }

    @Test
    void duplicatePing_isIdempotent() throws Exception {
        ping("2026-03-01T10:16:05Z", -33.9360, 18.8610);
        mvc.perform(post("/api/locations").with(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"dev-42\",\"timestamp\":\"2026-03-01T10:16:05Z\",\"lat\":-33.936,\"lon\":18.861}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stored").value(false));
    }

    @Test
    void invalidCoordinates_are400_andAnalystCannotWrite() throws Exception {
        mvc.perform(post("/api/locations").with(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"dev-42\",\"timestamp\":\"2026-03-01T10:16:05Z\",\"lat\":123,\"lon\":18.861}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/locations").with(analyst).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_id\":\"dev-42\",\"timestamp\":\"2026-03-01T10:16:05Z\",\"lat\":-33.9,\"lon\":18.8}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void unknownDevice_is404() throws Exception {
        mvc.perform(get("/api/devices/nobody/location/last").with(analyst)).andExpect(status().isNotFound());
    }
}
