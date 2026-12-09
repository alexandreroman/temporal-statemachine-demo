package io.temporal.workshops.booking.taxiride.worker;

import java.time.Duration;

import io.temporal.spring.boot.WorkflowImplementationOptionsCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.temporal.workshops.booking.taxiride.worker.workflow.BookingActivityOptions;

@Configuration(proxyBeanMethods = false)
class BookingWorkerConfiguration {

    /**
     * Gives every workflow registered by the starter the same default activity options, so the workflow code creates
     * its activity stub without inline options and the retry policy stays tunable from {@code application.yaml}.
     */
    @Bean
    WorkflowImplementationOptionsCustomizer bookingActivityOptionsCustomizer(
            @Value("${booking.retry.max-interval:5s}") Duration retryMaxInterval) {
        var activityOptions = BookingActivityOptions.create(retryMaxInterval);
        return (builder, worker, workflowImplementationClass, workflowMethod) ->
                builder.setDefaultActivityOptions(activityOptions);
    }
}
