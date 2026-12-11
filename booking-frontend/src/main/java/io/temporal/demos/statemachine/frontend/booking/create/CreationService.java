package io.temporal.demos.statemachine.frontend.booking.create;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.demos.statemachine.api.BookingRequest;
import io.temporal.demos.statemachine.api.BookingWorkflow;
import io.temporal.demos.statemachine.api.Bookings;
import io.temporal.demos.statemachine.api.DemoOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Starts booking workflows. The frontend is a client only: it asks the Temporal server to start a workflow, which
 * then runs on the worker.
 */
@Service
class CreationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CreationService.class);

    private final WorkflowClient client;

    CreationService(WorkflowClient client) {
        this.client = client;
    }

    /**
     * Starts a booking from the form and returns its booking ID.
     *
     * @throws ResponseStatusException 400 when the form misses a field the start needs or asks for an activity latency
     *                                 out of range
     */
    String start(NewBookingForm form) {
        validate(form);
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

    /**
     * Rejects a form the browser would not have sent, since its inputs are {@code required}: the customer name and the
     * pickup time go into the memo, and the start cannot do without them.
     */
    static void validate(NewBookingForm form) {
        if (form.customerName() == null || form.customerName().isBlank()) {
            throw badRequest("Customer name is required");
        }
        if (form.pickupTime() == null) {
            throw badRequest("Pickup time is required");
        }
        // A guard on a demo parameter, not a business rule: a latency longer than the activities' start-to-close
        // timeout would make every attempt time out, and the booking retry forever.
        var maxLatencyMillis = DemoOptions.MAX_ACTIVITY_LATENCY.toMillis();
        if (form.activityLatencyMillis() < 0 || form.activityLatencyMillis() > maxLatencyMillis) {
            throw badRequest("Activity latency must be between 0 and " + maxLatencyMillis + " ms");
        }
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    /**
     * Starts {@code count} bookings with random rides, dealing their scenarios from a shuffled deck: a batch of 10
     * always shows the same mix of outcomes on stage, most bookings confirmed and a few cancelled on their own.
     */
    CreatedBookings createRandom(int count) {
        var random = ThreadLocalRandom.current();
        var bookingIds = new ArrayList<String>();
        for (var scenario : deck(count, random)) {
            var request = randomRequest(scenario, random, Instant.now());
            start(request);
            bookingIds.add(request.bookingId());
        }
        return new CreatedBookings(bookingIds);
    }

    /** Deals {@code count} scenarios from as many shuffled 10-card decks as needed: a multiple of 10 keeps the mix. */
    static List<Scenario> deck(int count, RandomGenerator random) {
        var cards = new ArrayList<Scenario>();
        while (cards.size() < count) {
            for (var scenario : Scenario.values()) {
                for (var i = 0; i < scenario.perDeck; i++) {
                    cards.add(scenario);
                }
            }
        }
        Collections.shuffle(cards, random);
        return List.copyOf(cards.subList(0, count));
    }

    /**
     * Builds a booking for the given scenario, with a random ride and activity latency. The randomness stays here, on
     * the client: the drawn values travel in the request, which Temporal records in the workflow history, so the
     * workflow itself stays deterministic.
     */
    static BookingRequest randomRequest(Scenario scenario, RandomGenerator random, Instant now) {
        var ride = RandomRides.pick(random);

        Instant pickupTime;
        Duration assignmentLeadTime;
        if (scenario == Scenario.NO_DRIVER) {
            // Same timing as the form's "No driver" preset: the driver deadline passes about 10 s after the start.
            pickupTime = now.plusSeconds(40);
            assignmentLeadTime = Duration.ofSeconds(30);
        } else {
            // Minutes before the deadline: enough to open the booking and play with it during the demo.
            pickupTime = now.plusSeconds(random.nextLong(5 * 60, 15 * 60 + 1));
            assignmentLeadTime = Duration.ofMinutes(1);
        }

        var demo = new DemoOptions(
                scenario == Scenario.SUPPLIER_REJECTS,
                scenario == Scenario.FLAKY_PAYMENT ? random.nextInt(1, 4) : 0,
                Duration.ofMillis(random.nextLong(300, 1001)));
        return new BookingRequest(
                newBookingId(),
                ride.customerName(),
                ride.pickupAddress(),
                ride.dropoffAddress(),
                pickupTime,
                assignmentLeadTime,
                demo);
    }

    private void start(BookingRequest request) {
        var options = WorkflowOptions.newBuilder()
                // One workflow ID per booking: Temporal refuses to start a second running execution with the same ID.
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

    /** Scenarios of the random bookings, with how many cards of each a 10-card deck holds. */
    enum Scenario {
        HAPPY_PATH(6),
        FLAKY_PAYMENT(2),
        SUPPLIER_REJECTS(1),
        NO_DRIVER(1);

        private final int perDeck;

        Scenario(int perDeck) {
            this.perDeck = perDeck;
        }
    }
}
