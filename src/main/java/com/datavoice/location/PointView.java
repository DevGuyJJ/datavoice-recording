package com.datavoice.location;

import java.time.Instant;

public record PointView(Instant timestamp, double lat, double lon) {
}
