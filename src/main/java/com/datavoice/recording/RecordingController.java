package com.datavoice.recording;

import com.datavoice.recording.RecordingRepository.Session;
import com.datavoice.speech.SpeechService;
import com.datavoice.web.ApiException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/recordings")
@PreAuthorize("hasAnyRole('ADMIN','ANALYST')")
public class RecordingController {

    private final RecordingRepository repo;
    private final RecordingFiles files;
    private final SpeechService speech;

    public RecordingController(RecordingRepository repo, RecordingFiles files, SpeechService speech) {
        this.repo = repo;
        this.files = files;
        this.speech = speech;
    }

    /** Search by device and start-time range (both optional), newest first. */
    @GetMapping
    public List<RecordingView> search(
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        if (from != null && to != null && from.isAfter(to)) {
            throw ApiException.badRequest("'from' must not be after 'to'");
        }
        int limit = Math.min(Math.max(size, 1), 200);
        int offset = Math.max(page, 0) * limit;
        return repo.search(deviceId, from, to, limit, offset);
    }

    /** Download by id. The file path comes from the database, never from the request. */
    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable UUID id) throws IOException {
        Session s = repo.findById(id).orElseThrow(() -> ApiException.notFound("Recording not found"));
        if (!"STOPPED".equals(s.status()) || s.filePath() == null) {
            throw ApiException.conflict("Recording is not finalised yet");
        }
        Path file = files.resolveForDownload(s.filePath());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("audio/wav"))
                .contentLength(Files.size(file))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(id + ".wav").build().toString())
                .body(new FileSystemResource(file));
    }

    /** Admin only: calls the HTTPS speech service and stores the combined transcript + summary. */
    @PostMapping("/{id}/transcribe")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> transcribe(@PathVariable UUID id) {
        return Map.of("recordingId", id, "content", speech.transcribe(id));
    }

    @GetMapping("/{id}/transcript")
    public Map<String, Object> transcript(@PathVariable UUID id) {
        String content = repo.findTranscript(id)
                .orElseThrow(() -> ApiException.notFound("No transcript for this recording"));
        return Map.of("recordingId", id, "content", content);
    }
}
