package com.datavoice.recording;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.datavoice.config.StorageProperties;
import com.datavoice.web.ApiException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Pure unit test: no Docker needed. */
class RecordingFilesTest {

    @TempDir Path tmp;

    @Test
    void servesRegularFilesInsideBase() throws Exception {
        Path base = Files.createDirectory(tmp.resolve("rec"));
        Files.writeString(base.resolve("a.wav"), "x");
        RecordingFiles files = new RecordingFiles(new StorageProperties(base.toString()));
        assertThat(files.resolveForDownload("a.wav")).exists();
    }

    @Test
    void rejectsPathTraversal() throws Exception {
        Path base = Files.createDirectory(tmp.resolve("rec"));
        Files.writeString(tmp.resolve("secret.txt"), "top secret");
        RecordingFiles files = new RecordingFiles(new StorageProperties(base.toString()));
        assertThatThrownBy(() -> files.resolveForDownload("../secret.txt")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> files.resolveForDownload("/etc/passwd")).isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsSymlinksEvenInsideBase() throws Exception {
        Path base = Files.createDirectory(tmp.resolve("rec"));
        Path secret = Files.writeString(tmp.resolve("secret.txt"), "top secret");
        Files.createSymbolicLink(base.resolve("link.wav"), secret);
        RecordingFiles files = new RecordingFiles(new StorageProperties(base.toString()));
        assertThatThrownBy(() -> files.resolveForDownload("link.wav")).isInstanceOf(ApiException.class);
    }
}
