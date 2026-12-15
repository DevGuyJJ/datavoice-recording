package com.datavoice.location;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record PingRequest(
        @JsonProperty("device_id") @NotBlank String deviceId,
        @JsonProperty("timestamp") @NotNull Instant timestamp,
        @JsonProperty("lat") @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
        @JsonProperty("lon") @NotNull @DecimalMin("-180") @DecimalMax("180") Double lon) {
}
