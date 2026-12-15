package com.datavoice.recording;

import com.datavoice.config.StorageProperties;
import com.datavoice.web.ApiException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * All filesystem access for recordings.
 *
 * Lifecycle: "<id>.wav.part" while recording -> atomic rename to "<id>.wav" on stop, so the
 * database path only ever points at finalised files. File names are server-generated UUIDs;
 * the DB stores them relative to the base directory.
 */
@Component
public class RecordingFiles {

    private static final Logger log = LoggerFactory.getLogger(RecordingFiles.class);

    private final Path realBase;

    public RecordingFiles(StorageProperties props) throws IOException {
        Path base = Path.of(props.baseDir()).toAbsolutePath().normalize();
        Files.createDirectories(base);
        this.realBase = base.toRealPath();
    }

    public String fileNameFor(UUID sessionId) {
        return sessionId + ".wav";
    }

    /** Start of a recording: create the .part file. Removed again if the surrounding transaction rolls back. */
    public String createPartFile(UUID sessionId) {
        String name = fileNameFor(sessionId);
        Path part = partOf(name);
        try {
            WavPlaceholder.write(part, 0);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create recording file", e);
        }
        onRollback(() -> deleteQuietly(part));
        return name;
    }

    /** Stop of a recording that was started normally: complete the .part file and rename it. */
    public void finalizeExisting(String name, long durationMs) {
        Path part = partOf(name);
        Path done = realBase.resolve(name);
        moveIntoPlace(part, done, durationMs);
        onRollback(() -> {                       // best-effort: go back to "still recording"
            try {
                Files.move(done, part, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                log.warn("Could not revert finalised file {}", done, e);
            }
        });
    }

    /** Stop arrived first and the start came later: the final file is written in one go. */
    public void writeFinal(String name, long durationMs) {
        Path part = partOf(name);
        Path done = realBase.resolve(name);
        moveIntoPlace(part, done, durationMs);
        onRollback(() -> {
            deleteQuietly(part);
            deleteQuietly(done);
        });
    }

    /**
     * Resolve a stored relative path for reading. Rejects anything that escapes the base directory,
     * symlinks, and non-regular files. Callers never pass client input here, only DB values.
     */
    public Path resolveForDownload(String relative) {
        Path candidate = realBase.resolve(relative).normalize();
        if (!candidate.startsWith(realBase)
                || Files.isSymbolicLink(candidate)
                || !Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
            log.warn("Refusing to serve path outside storage or missing: {}", relative);
            throw ApiException.notFound("Recording file is not available");
        }
        try {
            if (!candidate.toRealPath().startsWith(realBase)) {
                throw ApiException.notFound("Recording file is not available");
            }
        } catch (IOException e) {
            throw ApiException.notFound("Recording file is not available");
        }
        return candidate;
    }

    private void moveIntoPlace(Path part, Path done, long durationMs) {
        try {
            WavPlaceholder.write(part, durationMs);
            Files.move(part, done, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot finalise recording file", e);
        }
    }

    private Path partOf(String name) {
        return realBase.resolve(name + ".part");
    }

    private static void deleteQuietly(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            log.warn("Could not delete {}", p, e);
        }
    }

    private static void onRollback(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        action.run();
                    }
                }
            });
        }
    }
}
