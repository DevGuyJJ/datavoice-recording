package com.datavoice.speech;

import com.datavoice.config.SpeechProperties;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class SpeechConfig {

    @Bean
    RestClient speechRestClient(SpeechProperties props) {
        Path ca = (props.caCertPath() == null || props.caCertPath().isBlank())
                ? null : Path.of(props.caCertPath());
        return TlsRestClientFactory.create(props.baseUrl(), ca, Duration.ofSeconds(props.timeoutSeconds()));
    }
}
