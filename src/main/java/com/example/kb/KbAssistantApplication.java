package com.example.kb;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class KbAssistantApplication {

    public static void main(String[] args) {
        SpringApplication.run(KbAssistantApplication.class, args);
    }
}
