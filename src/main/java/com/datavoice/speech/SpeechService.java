package com.datavoice.speech;

import com.datavoice.config.SpeechProperties;
import com.datavoice.recording.RecordingFiles;
import com.datavoice.recording.RecordingRepository;
import com.datavoice.recording.RecordingRepository.Session;
import com.datavoice.web.ApiException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import javax.net.ssl.SSLException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class SpeechService {

    record SpeechRequest(@JsonProperty("recording_id") String recordingId,
                         @JsonProperty("media_path") String mediaPath,
                         @JsonProperty("language") String language) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SpeechResponse(@JsonProperty("recording_id") String recordingId,
                          @JsonProperty("content") String content) {
    }

    private final RestClient client;
    private final RecordingRepository repo;
    private final RecordingFiles files;
    private final SpeechProperties props;

    public SpeechService(RestClient speechRestClient, RecordingRepository repo, RecordingFiles files,
                         SpeechProperties props) {
        this.client = speechRestClient;
        this.repo = repo;
        this.files = files;
        this.props = props;
    }

    /**
     * Transcribes a finished recording and stores "Transcript: ... Summary: ..." as one text field.
     * Idempotent: if a transcript already exists it is returned without calling the service again.
     * Deliberately not @Transactional: no DB transaction is held open during the network call.
     */
    public String transcribe(UUID recordingId) {
        Session s = repo.findById(recordingId).orElseThrow(() -> ApiException.notFound("Recording not found"));
        if (!"STOPPED".equals(s.status())) {
            throw ApiException.conflict("Only completed recordings can be transcribed (status: " + s.status() + ")");
        }
        Optional<String> existing = repo.findTranscript(recordingId);
        if (existing.isPresent()) {
            return existing.get();
        }

        Path media = files.resolveForDownload(s.filePath());
        SpeechResponse response;
        try {
            response = client.post().uri("/v1/transcribe")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new SpeechRequest(s.callId(), media.toString(), props.language()))
                    .retrieve()
                    .body(SpeechResponse.class);
        } catch (ResourceAccessException e) {
            throw ApiException.badGateway(describe(e), e);
        } catch (RestClientResponseException e) {
            throw ApiException.badGateway("Speech service answered HTTP " + e.getStatusCode().value(), e);
        }

        if (response == null || response.content() == null || response.content().isBlank()) {
            throw ApiException.badGateway("Speech service returned no content", null);
        }
        repo.saveTranscript(recordingId, response.content());
        return response.content();
    }

    private static String describe(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SSLException) {
                return "TLS handshake with the speech service failed: the server certificate is not trusted "
                        + "by the configured CA (datavoice.speech.ca-cert-path) or does not match the host name";
            }
        }
        return "Speech service is unreachable";
    }
}
