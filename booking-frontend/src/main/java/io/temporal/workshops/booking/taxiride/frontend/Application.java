package io.temporal.workshops.booking.taxiride.frontend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/** Web frontend of the Taxi Booking demo: a Temporal client that never runs a worker. */
@SpringBootApplication
@EnableConfigurationProperties(FrontendProperties.class)
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
