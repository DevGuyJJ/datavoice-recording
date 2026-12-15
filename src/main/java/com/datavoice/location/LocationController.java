package com.datavoice.location;

import com.datavoice.web.ApiException;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@PreAuthorize("hasAnyRole('ADMIN','ANALYST')")
public class LocationController {

    private final LocationRepository repo;

    public LocationController(LocationRepository repo) {
        this.repo = repo;
    }

    @PostMapping("/locations")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> ingest(@Valid @RequestBody PingRequest ping) {
        boolean stored = repo.insert(ping.deviceId(), ping.timestamp(), ping.lat(), ping.lon());
        return ResponseEntity.status(stored ? HttpStatus.CREATED : HttpStatus.OK).body(Map.of("stored", stored));
    }

    @GetMapping("/devices/{deviceId}/location/last")
    public PointView last(@PathVariable String deviceId) {
        return repo.last(deviceId).orElseThrow(() -> ApiException.notFound("No location for device"));
    }

    /** Ordered (oldest first) points in [from, to]. */
    @GetMapping("/devices/{deviceId}/locations")
    public List<PointView> range(
            @PathVariable String deviceId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "1000") int limit) {
        if (from.isAfter(to)) {
            throw ApiException.badRequest("'from' must not be after 'to'");
        }
        return repo.range(deviceId, from, to, Math.min(Math.max(limit, 1), 10_000));
    }
}
