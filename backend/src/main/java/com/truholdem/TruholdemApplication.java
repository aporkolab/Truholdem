package com.truholdem;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class TruholdemApplication {

    public static void main(String[] args) {
        SpringApplication.run(TruholdemApplication.class, args);
    }
}
