package io.temporal.workshops.booking.taxiride.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import io.temporal.common.converter.DataConverter;
import io.temporal.common.converter.DefaultDataConverter;
import org.junit.jupiter.api.Test;

class BookingContractTest {

    private static final Instant PICKUP_TIME = Instant.parse("2026-01-15T10:00:00Z");

    @Test
    void deadlineIsPickupTimeMinusLeadTime() {
        var request = newRequest(null);

        assertEquals(Instant.parse("2026-01-15T09:59:00Z"), request.deadline());
    }

    @Test
    void nullDemoOptionsMeanDefaults() {
        assertEquals(DemoOptions.defaults(), newRequest(null).demo());
        assertEquals(DemoOptions.defaults(), new DemoOptions(false, 0, null));
        assertEquals(Duration.ofMillis(500), DemoOptions.defaults().activityLatency());
    }

    // Workflow inputs and Query results go through Temporal's data converter, so the records must survive it.
    @Test
    void viewSurvivesTemporalDefaultDataConverter() {
        var converter = DefaultDataConverter.newDefaultInstance();
        var request = newRequest(new DemoOptions(true, 3, Duration.ofSeconds(2)));
        var view = new BookingView(
                request,
                BookingStatus.CONFIRMED,
                null,
                List.of(new Transition(null, BookingStatus.REQUESTED, PICKUP_TIME, "Booking requested")),
                List.of(),
                null,
                List.of(BookingAction.ASSIGN_DRIVER, BookingAction.CANCEL));

        assertEquals(view, roundTrip(converter, view, BookingView.class));
    }

    private static BookingRequest newRequest(DemoOptions demo) {
        return new BookingRequest(
                "8f3a2c", "Ada Lovelace", "1 Main St", "2 Station Rd", PICKUP_TIME, Duration.ofMinutes(1), demo);
    }

    private static <T> T roundTrip(DataConverter converter, T value, Class<T> type) {
        var payload = converter.toPayload(value).orElseThrow();
        return converter.fromPayload(payload, type, type);
    }
}
