package com.carbook.rides;

import com.carbook.rides.client.ClientProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * rides-service entry point.
 */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(ClientProperties.class)
public class RidesServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RidesServiceApplication.class, args);
    }
}
