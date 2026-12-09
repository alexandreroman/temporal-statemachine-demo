package io.temporal.workshops.booking.taxiride.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Runs the Temporal Worker: the Temporal Spring Boot starter finds the classes annotated with {@code @WorkflowImpl}
 * and {@code @ActivityImpl} and polls their task queue. There is no web server: the worker only talks to Temporal.
 */
@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
