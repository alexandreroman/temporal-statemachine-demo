package io.temporal.workshops.booking.taxiride.worker.activity;

import io.temporal.activity.Activity;
import io.temporal.failure.ApplicationFailure;
import io.temporal.spring.boot.ActivityImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import io.temporal.workshops.booking.taxiride.api.BookingRequest;
import io.temporal.workshops.booking.taxiride.api.Bookings;

/**
 * Fake supplier, payment gateway and notification service. Failures are injected from the request's
 * {@link io.temporal.workshops.booking.taxiride.api.DemoOptions}, so each booking of the demo can play a different
 * scenario. Unlike workflow code, activities are free to sleep, log and call external systems.
 */
@Component
@ActivityImpl(taskQueues = Bookings.TASK_QUEUE)
class BookingActivitiesImpl implements BookingActivities {

    private static final Logger LOGGER = LoggerFactory.getLogger(BookingActivitiesImpl.class);

    @Override
    public void reserveWithSupplier(BookingRequest request) {
        simulateLatency(request);
        if (request.demo().supplierRejects()) {
            LOGGER.atWarn()
                    .setMessage("Supplier rejected the reservation")
                    .addKeyValue("bookingId", request.bookingId())
                    .log();
            // Non-retryable: retrying will not change the supplier's answer, so the workflow compensates at once.
            throw ApplicationFailure.newNonRetryableFailure(
                    "Supplier rejected the reservation (simulated)", "SupplierRejected");
        }
        LOGGER.atInfo()
                .setMessage("Ride reserved with the supplier")
                .addKeyValue("bookingId", request.bookingId())
                .log();
    }

    @Override
    public void capturePayment(BookingRequest request) {
        simulateLatency(request);
        var attempt = Activity.getExecutionContext().getInfo().getAttempt();
        if (attempt <= request.demo().paymentTransientFailures()) {
            LOGGER.atWarn()
                    .setMessage("Payment gateway unavailable")
                    .addKeyValue("bookingId", request.bookingId())
                    .addKeyValue("attempt", attempt)
                    .log();
            // Retryable: Temporal schedules the next attempt itself, no error table and no manual replay needed.
            throw ApplicationFailure.newFailure(
                    "Payment gateway unavailable (simulated, attempt %d)".formatted(attempt),
                    "PaymentGatewayUnavailable");
        }
        LOGGER.atInfo()
                .setMessage("Payment captured")
                .addKeyValue("bookingId", request.bookingId())
                .addKeyValue("attempt", attempt)
                .log();
    }

    @Override
    public void refundPayment(BookingRequest request) {
        simulateLatency(request);
        LOGGER.atInfo()
                .setMessage("Payment refunded")
                .addKeyValue("bookingId", request.bookingId())
                .log();
    }

    @Override
    public void cancelWithSupplier(BookingRequest request) {
        simulateLatency(request);
        LOGGER.atInfo()
                .setMessage("Reservation cancelled with the supplier")
                .addKeyValue("bookingId", request.bookingId())
                .log();
    }

    @Override
    public void notifyCustomer(BookingRequest request, String message) {
        simulateLatency(request);
        LOGGER.atInfo()
                .setMessage("Customer notified")
                .addKeyValue("bookingId", request.bookingId())
                .addKeyValue("customer", request.customerName())
                .addKeyValue("notification", message)
                .log();
    }

    private static void simulateLatency(BookingRequest request) {
        try {
            Thread.sleep(request.demo().activityLatency());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw Activity.wrap(e);
        }
    }
}
