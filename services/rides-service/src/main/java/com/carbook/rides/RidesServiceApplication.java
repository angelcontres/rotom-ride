package com.carbook.rides;

import com.carbook.rides.client.ClientProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * rides-service entry point.
 */
@SpringBootApplication
@EnableConfigurationProperties(ClientProperties.class)
public class RidesServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RidesServiceApplication.class, args);
    }
}
