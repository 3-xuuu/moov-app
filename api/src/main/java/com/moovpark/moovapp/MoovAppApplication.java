package com.moovpark.moovapp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class MoovAppApplication {

    public static void main(String[] args) {
        SpringApplication.run(MoovAppApplication.class, args);
    }
}
