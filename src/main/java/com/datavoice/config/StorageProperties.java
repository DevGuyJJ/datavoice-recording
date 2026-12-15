package com.datavoice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("datavoice.storage")
public record StorageProperties(String baseDir) {
}
