package com.datavoice.speech;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Starts a local HTTPS server whose certificate is signed by a CA generated with keytool, then proves:
 * the call succeeds only when the client trusts that CA, and hostname verification stays on.
 * No Docker needed.
 */
class TlsTrustTest {

    private static final String PW = "changeit";   // throw-away test keystores only

    @TempDir static Path dir;
    static Path trustedCaPem;
    static Path otherCaPem;
    static HttpsServer server;
    static int port;

    @BeforeAll
    static void startServer() throws Exception {
        Path caStore = dir.resolve("ca.p12");
        trustedCaPem = newCa(caStore, "CN=Test CA", "ca.pem");
        otherCaPem = newCa(dir.resolve("other.p12"), "CN=Some Other CA", "other.pem");

        Path srv = dir.resolve("server.p12");
        Path csr = dir.resolve("server.csr");
        Path signed = dir.resolve("server.pem");
        keytool("-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost",
                "-validity", "30", "-keystore", srv.toString(), "-storetype", "PKCS12", "-storepass", PW);
        keytool("-certreq", "-alias", "server", "-keystore", srv.toString(), "-storepass", PW,
                "-file", csr.toString());
        keytool("-gencert", "-alias", "ca", "-keystore", caStore.toString(), "-storepass", PW,
                "-infile", csr.toString(), "-outfile", signed.toString(), "-rfc",
                "-ext", "san=dns:localhost", "-validity", "30");
        keytool("-importcert", "-noprompt", "-alias", "ca", "-keystore", srv.toString(), "-storepass", PW,
                "-file", trustedCaPem.toString());
        keytool("-importcert", "-alias", "server", "-keystore", srv.toString(), "-storepass", PW,
                "-file", signed.toString());

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(srv)) {
            ks.load(in, PW.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, PW.toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);

        server = HttpsServer.create(new InetSocketAddress(0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(ctx));
        server.createContext("/v1/transcribe", exchange -> {
            byte[] body = "{\"recording_id\":\"c1\",\"content\":\"Transcript: hi Summary: greeting\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void succeedsWhenClientTrustsTheConfiguredCa() {
        RestClient client = TlsRestClientFactory.create("https://localhost:" + port, trustedCaPem, Duration.ofSeconds(5));
        assertThat(call(client)).contains("Transcript:");
    }

    @Test
    void failsWhenClientTrustsADifferentCa() {
        RestClient client = TlsRestClientFactory.create("https://localhost:" + port, otherCaPem, Duration.ofSeconds(5));
        assertThatThrownBy(() -> call(client))
                .isInstanceOf(ResourceAccessException.class)
                .matches(TlsTrustTest::hasSslCause);
    }

    @Test
    void failsWithDefaultJvmTrustStore() {
        RestClient client = TlsRestClientFactory.create("https://localhost:" + port, null, Duration.ofSeconds(5));
        assertThatThrownBy(() -> call(client))
                .isInstanceOf(ResourceAccessException.class)
                .matches(TlsTrustTest::hasSslCause);
    }

    @Test
    void failsOnHostnameMismatchEvenWithTrustedCa() {
        // The certificate only has SAN DNS:localhost, so connecting by IP must not verify.
        RestClient client = TlsRestClientFactory.create("https://127.0.0.1:" + port, trustedCaPem, Duration.ofSeconds(5));
        assertThatThrownBy(() -> call(client))
                .isInstanceOf(ResourceAccessException.class)
                .matches(TlsTrustTest::hasSslCause);
    }

    private static String call(RestClient client) {
        return client.post().uri("/v1/transcribe").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("recording_id", "c1")).retrieve().body(String.class);
    }

    private static boolean hasSslCause(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof SSLException) {
                return true;
            }
        }
        return false;
    }

    private static Path newCa(Path store, String dn, String pemName) throws Exception {
        Path pem = dir.resolve(pemName);
        keytool("-genkeypair", "-alias", "ca", "-keyalg", "RSA", "-keysize", "2048", "-dname", dn,
                "-validity", "30", "-ext", "bc:c", "-ext", "ku:c=keyCertSign,cRLSign",
                "-keystore", store.toString(), "-storetype", "PKCS12", "-storepass", PW);
        keytool("-exportcert", "-rfc", "-alias", "ca", "-keystore", store.toString(), "-storepass", PW,
                "-file", pem.toString());
        return pem;
    }

    private static void keytool(String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        cmd.addAll(List.of(args));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException("keytool failed: " + String.join(" ", args) + "\n" + out);
        }
    }
}
