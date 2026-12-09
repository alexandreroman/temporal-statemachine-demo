package io.temporal.workshops.booking.taxiride.worker.activity;

import io.temporal.activity.ActivityInterface;

import io.temporal.workshops.booking.taxiride.api.BookingRequest;

/**
 * Side effects of a booking: calls to the supplier, the payment gateway and the customer. Activities are where I/O
 * belongs; Temporal records their results in the history and retries them on failure, following the policy in
 * {@code BookingActivityOptions}.
 */
@ActivityInterface
public interface BookingActivities {

    void reserveWithSupplier(BookingRequest request);

    void capturePayment(BookingRequest request);

    /** Compensation of {@link #capturePayment}. */
    void refundPayment(BookingRequest request);

    /** Compensation of {@link #reserveWithSupplier}. */
    void cancelWithSupplier(BookingRequest request);

    void notifyCustomer(BookingRequest request, String message);
}
