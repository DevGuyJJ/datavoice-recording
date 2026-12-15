package com.datavoice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("datavoice.speech")
public record SpeechProperties(@DefaultValue("https://localhost:8443") String baseUrl,
                               String caCertPath,
                               @DefaultValue("10") int timeoutSeconds,
                               @DefaultValue("en-ZA") String language) {
}
