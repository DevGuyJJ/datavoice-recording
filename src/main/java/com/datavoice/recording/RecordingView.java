package com.datavoice.recording;

import java.time.Instant;
import java.util.UUID;

/** API representation. Deliberately has no file path: clients download by id only. */
public record RecordingView(UUID id, String callId, String deviceId, Instant startedAt, Instant stoppedAt,
                            Long durationMs, String status, boolean hasTranscript, String filePath) {
}
