package io.temporal.demos.statemachine.worker.activity;

import io.temporal.spring.boot.ActivityImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.FeedbackRequest;

/** Fake notification service for the feedback reminder: it only logs, like the booking notifications. */
@Component
@ActivityImpl(taskQueues = Bookings.TASK_QUEUE)
class FeedbackActivitiesImpl implements FeedbackActivities {
    private static final Logger LOGGER = LoggerFactory.getLogger(FeedbackActivitiesImpl.class);

    @Override
    public void remindToRate(FeedbackRequest request) {
        LOGGER.atInfo()
                .setMessage("Customer reminded to rate the ride")
                .addKeyValue("bookingId", request.bookingId())
                .addKeyValue("customer", request.customerName())
                .addKeyValue("driverId", request.driverId())
                .log();
    }
}
