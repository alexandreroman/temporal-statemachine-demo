package io.temporal.workshops.booking.taxiride.frontend.booking.create;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.workshops.booking.taxiride.api.BookingRequest;
import io.temporal.workshops.booking.taxiride.api.BookingWorkflow;
import io.temporal.workshops.booking.taxiride.api.Bookings;
import io.temporal.workshops.booking.taxiride.api.DemoOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Starts booking workflows. The frontend is a client only: it asks the Temporal server to start a workflow, which
 * then runs on the worker.
 */
@Service
class CreationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CreationService.class);

    private static final List<String> CUSTOMERS = List.of(
            "Alice Martin", "Bob Durand", "Chloe Bernard", "David Petit", "Emma Robert",
            "Felix Richard", "Grace Moreau", "Hugo Laurent", "Ines Simon", "Jules Michel");

    private static final List<String> ADDRESSES = List.of(
            "Central Station", "Airport Terminal 2", "City Hall", "Convention Center", "Old Harbour",
            "University Campus", "Grand Hotel", "Riverside Park", "Business District", "Opera House");

    private final WorkflowClient client;

    CreationService(WorkflowClient client) {
        this.client = client;
    }

    /** Starts a booking from the form and returns its booking ID. */
    String start(NewBookingForm form) {
        var demo = new DemoOptions(
                form.supplierRejects(),
                form.paymentTransientFailures(),
                Duration.ofMillis(form.activityLatencyMillis()));
        var request = new BookingRequest(
                newBookingId(),
                form.customerName(),
                form.pickupAddress(),
                form.dropoffAddress(),
                form.pickupTime().atZone(ZoneId.systemDefault()).toInstant(),
                Duration.ofSeconds(form.assignmentLeadTimeSeconds()),
                demo);
        start(request);
        return request.bookingId();
    }

    /** Starts {@code count} happy-path bookings with random customers and addresses. */
    CreatedBookings createRandom(int count) {
        var random = ThreadLocalRandom.current();
        var bookingIds = new ArrayList<String>();
        for (var i = 0; i < count; i++) {
            var pickup = ADDRESSES.get(random.nextInt(ADDRESSES.size()));
            var dropoff = ADDRESSES.get(random.nextInt(ADDRESSES.size()));
            var pickupIn = Duration.ofSeconds(random.nextLong(5 * 60, 15 * 60 + 1));
            var request = new BookingRequest(
                    newBookingId(),
                    CUSTOMERS.get(random.nextInt(CUSTOMERS.size())),
                    pickup,
                    dropoff,
                    Instant.now().plus(pickupIn),
                    Duration.ofMinutes(1),
                    DemoOptions.defaults());
            start(request);
            bookingIds.add(request.bookingId());
        }
        return new CreatedBookings(bookingIds);
    }

    private void start(BookingRequest request) {
        var options = WorkflowOptions.newBuilder()
                // One workflow ID per booking: Temporal refuses to start a second execution with the same ID.
                .setWorkflowId(Bookings.workflowId(request.bookingId()))
                .setTaskQueue(Bookings.TASK_QUEUE)
                // The memo comes back with list results, so the list shows customer and pickup time without
                // querying each workflow. The time is stored as text so it reads well in the Temporal UI.
                .setMemo(Map.of(
                        Bookings.MEMO_CUSTOMER_NAME, request.customerName(),
                        Bookings.MEMO_PICKUP_TIME, request.pickupTime().toString()))
                .build();
        var workflow = client.newWorkflowStub(BookingWorkflow.class, options);
        // Returns as soon as the server has recorded the start: the workflow itself runs on the worker.
        WorkflowClient.start(workflow::book, request);
        LOGGER.atInfo()
                .setMessage("Booking started")
                .addKeyValue("bookingId", request.bookingId())
                .log();
    }

    private static String newBookingId() {
        // Six hex digits: short enough to read aloud during the demo.
        return "%06x".formatted(ThreadLocalRandom.current().nextInt(0x1000000));
    }
}
