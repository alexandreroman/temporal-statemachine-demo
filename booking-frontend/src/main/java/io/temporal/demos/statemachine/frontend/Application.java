package io.temporal.demos.statemachine.frontend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/** Web frontend of the State Machine demo (taxi booking use case): a Temporal client that never runs a worker. */
@SpringBootApplication
@EnableConfigurationProperties(FrontendProperties.class)
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
