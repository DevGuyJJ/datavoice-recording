package com.datavoice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("datavoice.bootstrap")
public record BootstrapProperties(String adminUsername, String adminPassword,
                                  String analystUsername, String analystPassword) {
}
