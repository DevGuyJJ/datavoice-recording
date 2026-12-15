package com.datavoice.speech;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Builds an HTTPS client that trusts exactly the CA certificate(s) in a PEM file.
 *
 * Nothing is relaxed: the standard X.509 path validation runs against that CA, and the JDK
 * HttpClient performs HTTPS hostname verification (the server cert needs a matching SAN).
 * No custom HostnameVerifier and no trust-all TrustManager anywhere.
 */
public final class TlsRestClientFactory {

    private TlsRestClientFactory() {
    }

    public static SSLContext sslContextTrusting(Path caPem) throws IOException, GeneralSecurityException {
        KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
        trust.load(null, null);

        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        int count = 0;
        try (InputStream in = Files.newInputStream(caPem)) {
            for (Certificate cert : factory.generateCertificates(in)) {
                trust.setCertificateEntry("speech-ca-" + count++, cert);
            }
        }
        if (count == 0) {
            throw new IllegalStateException("No certificates found in " + caPem);
        }

        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, tmf.getTrustManagers(), null);
        return context;
    }

    /** @param caPem PEM file to trust; if null, the JVM's default trust store is used. */
    public static RestClient create(String baseUrl, Path caPem, Duration timeout) {
        try {
            HttpClient.Builder http = HttpClient.newBuilder().connectTimeout(timeout);
            if (caPem != null) {
                http.sslContext(sslContextTrusting(caPem));
            }
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http.build());
            factory.setReadTimeout(timeout);
            return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Cannot configure TLS trust from " + caPem, e);
        }
    }
}
