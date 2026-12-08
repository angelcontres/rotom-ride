package com.carbook.rides;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * CBK-05: esqueleto de arranque y registro en Eureka.
 * El CRUD de rutas/cupos y la Saga llegan en EP-02 (CBK-06 a CBK-10).
 */
@SpringBootApplication
public class RidesServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RidesServiceApplication.class, args);
    }
}
