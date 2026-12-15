package com.datavoice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("datavoice.rabbit")
public record MessagingProperties(@DefaultValue("5") int maxAttempts,
                                  @DefaultValue("5000") long retryDelayMs) {
}
