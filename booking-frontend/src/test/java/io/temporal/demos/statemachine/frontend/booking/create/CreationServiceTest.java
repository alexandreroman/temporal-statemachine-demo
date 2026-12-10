package io.temporal.demos.statemachine.frontend.booking.create;

import static io.temporal.demos.statemachine.frontend.booking.create.CreationService.Scenario.FLAKY_PAYMENT;
import static io.temporal.demos.statemachine.frontend.booking.create.CreationService.Scenario.HAPPY_PATH;
import static io.temporal.demos.statemachine.frontend.booking.create.CreationService.Scenario.NO_DRIVER;
import static io.temporal.demos.statemachine.frontend.booking.create.CreationService.Scenario.SUPPLIER_REJECTS;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import io.temporal.demos.statemachine.api.BookingRequest;
import io.temporal.demos.statemachine.frontend.booking.create.CreationService.Scenario;
import org.junit.jupiter.api.Test;

class CreationServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    /** Draws per scenario: enough to hit the edges of every random range. */
    private static final int DRAWS = 200;

    // The live demo relies on every batch of 10 showing each outcome.
    @Test
    void deckOfTenHoldsTheExactMix() {
        var deck = CreationService.deck(10, new Random(42));

        assertThat(deck).hasSize(10);
        assertThat(deck.stream().filter(HAPPY_PATH::equals).count()).isEqualTo(6);
        assertThat(deck.stream().filter(FLAKY_PAYMENT::equals).count()).isEqualTo(2);
        assertThat(deck.stream().filter(SUPPLIER_REJECTS::equals).count()).isEqualTo(1);
        assertThat(deck.stream().filter(NO_DRIVER::equals).count()).isEqualTo(1);
    }

    @Test
    void deckDealsAnyCount() {
        assertThat(CreationService.deck(0, new Random(42))).isEmpty();
        assertThat(CreationService.deck(3, new Random(42))).hasSize(3);
        assertThat(CreationService.deck(25, new Random(42))).hasSize(25);
    }

    @Test
    void rideGoesBetweenTwoDifferentKnownAddresses() {
        for (var scenario : Scenario.values()) {
            for (var request : randomRequests(scenario)) {
                assertThat(RandomRides.CUSTOMERS).contains(request.customerName());
                assertThat(RandomRides.ADDRESSES).contains(request.pickupAddress(), request.dropoffAddress());
                assertThat(request.dropoffAddress()).isNotEqualTo(request.pickupAddress());
            }
        }
    }

    @Test
    void activityLatencyStaysBetween300And1000Millis() {
        for (var scenario : Scenario.values()) {
            for (var request : randomRequests(scenario)) {
                assertThat(request.demo().activityLatency())
                        .isBetween(Duration.ofMillis(300), Duration.ofMillis(1000));
            }
        }
    }

    @Test
    void happyPathInjectsNoFailure() {
        for (var request : randomRequests(HAPPY_PATH)) {
            assertMinutesAhead(request);
            assertThat(request.demo().supplierRejects()).isFalse();
            assertThat(request.demo().paymentTransientFailures()).isZero();
        }
    }

    @Test
    void flakyPaymentFailsOneToThreeTimes() {
        for (var request : randomRequests(FLAKY_PAYMENT)) {
            assertMinutesAhead(request);
            assertThat(request.demo().supplierRejects()).isFalse();
            assertThat(request.demo().paymentTransientFailures()).isBetween(1, 3);
        }
    }

    @Test
    void supplierRejectsWithoutPaymentFailures() {
        for (var request : randomRequests(SUPPLIER_REJECTS)) {
            assertMinutesAhead(request);
            assertThat(request.demo().supplierRejects()).isTrue();
            assertThat(request.demo().paymentTransientFailures()).isZero();
        }
    }

    // Same timing as the form's "No driver" preset: the deadline passes 10 s after the start.
    @Test
    void noDriverMissesItsDeadlineTenSecondsAfterTheStart() {
        for (var request : randomRequests(NO_DRIVER)) {
            assertThat(request.pickupTime()).isEqualTo(NOW.plusSeconds(40));
            assertThat(request.assignmentLeadTime()).isEqualTo(Duration.ofSeconds(30));
            assertThat(request.demo().supplierRejects()).isFalse();
            assertThat(request.demo().paymentTransientFailures()).isZero();
        }
    }

    /** Draws from a seeded generator, so a failure replays identically. */
    private static List<BookingRequest> randomRequests(Scenario scenario) {
        var random = new Random(42);
        var requests = new ArrayList<BookingRequest>();
        for (var i = 0; i < DRAWS; i++) {
            requests.add(CreationService.randomRequest(scenario, random, NOW));
        }
        return requests;
    }

    private static void assertMinutesAhead(BookingRequest request) {
        assertThat(request.assignmentLeadTime()).isEqualTo(Duration.ofMinutes(1));
        assertThat(request.pickupTime()).isBetween(NOW.plus(Duration.ofMinutes(5)), NOW.plus(Duration.ofMinutes(15)));
    }
}
