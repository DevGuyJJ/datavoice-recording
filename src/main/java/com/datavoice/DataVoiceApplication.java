package com.datavoice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class DataVoiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(DataVoiceApplication.class, args);
    }
}
