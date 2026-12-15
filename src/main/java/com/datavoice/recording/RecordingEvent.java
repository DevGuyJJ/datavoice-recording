package com.datavoice.recording;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RecordingEvent(
        @JsonProperty("type") String type,
        @JsonProperty("event_id") String eventId,
        @JsonProperty("call_id") String callId,
        @JsonProperty("device_id") String deviceId,
        @JsonProperty("timestamp") Instant timestamp) {
}
