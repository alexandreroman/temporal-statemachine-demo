package io.temporal.demos.statemachine.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.google.protobuf.ByteString;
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
                BookingStatus.DRIVER_ASSIGNED,
                "driver-42",
                List.of(new Transition(null, BookingStatus.REQUESTED, PICKUP_TIME, "Booking requested")),
                List.of(),
                null,
                List.of(BookingAction.PICK_UP, BookingAction.CANCEL),
                List.of(
                        new AllowedTransition(BookingStatus.REQUESTED, BookingStatus.CONFIRMED, null),
                        new AllowedTransition(
                                BookingStatus.CONFIRMED, BookingStatus.CANCELLING, BookingAction.CANCEL)),
                // NON_DEFAULT leaves 0 minutes out of the payload: the ETA must still read back as "arriving",
                // not as "no ETA".
                new DriverEta(0, PICKUP_TIME),
                List.of(
                        new ReceivedSignal(
                                "driverEta", PICKUP_TIME, "-1", false, "Ignored: minutes must be 0 or more", 0),
                        new ReceivedSignal("driverEta", PICKUP_TIME, "0", true, "Driver 0 min away", 3)),
                Bookings.feedbackWorkflowId(request.bookingId()));

        var readBack = roundTrip(converter, view, BookingView.class);

        assertEquals(view, readBack);
        assertEquals(0, readBack.driverEta().minutes());
    }

    @Test
    void defaultValuesAreLeftOutOfThePayload() {
        var converter = DefaultDataConverter.newDefaultInstance();
        var view = new BookingView(
                newRequest(DemoOptions.defaults()),
                BookingStatus.REQUESTED,
                null,
                List.of(new Transition(null, BookingStatus.REQUESTED, PICKUP_TIME, "Booking requested")),
                List.of(),
                null,
                List.of(),
                List.of(),
                null,
                List.of(),
                null);

        var payload = converter.toPayload(view).orElseThrow();
        var json = payload.getData().toStringUtf8();

        var omittedKeys = List.of(
                "driverId", "failureReason", "compensations", "availableActions", "stateMachine",
                "driverEta", "signals", "feedbackWorkflowId", "supplierRejects", "paymentTransientFailures", "from");
        for (var key : omittedKeys) {
            assertFalse(json.contains("\"" + key + "\""), key + " should be left out of " + json);
        }
        // An omitted state machine comes back as an empty list, like the other lists.
        var readBack = converter.fromPayload(payload, BookingView.class, BookingView.class);
        assertEquals(view, readBack);
        assertEquals(List.of(), readBack.stateMachine());
        assertEquals(List.of(), readBack.signals());
    }

    @Test
    void feedbackWorkflowIdIsDerivedFromTheBookingId() {
        assertEquals("booking-8f3a2c-feedback", Bookings.feedbackWorkflowId("8f3a2c"));
    }

    @Test
    void ratedFeedbackViewSurvivesTemporalDefaultDataConverter() {
        var converter = DefaultDataConverter.newDefaultInstance();
        var view = new FeedbackView(
                new FeedbackRequest("8f3a2c", "Ada Lovelace", "driver-42"),
                FeedbackState.RATED,
                5,
                "Smooth ride",
                PICKUP_TIME.plusSeconds(40),
                true,
                PICKUP_TIME.plusSeconds(30),
                PICKUP_TIME.plusSeconds(120));

        assertEquals(view, roundTrip(converter, view, FeedbackView.class));
    }

    @Test
    void unratedFeedbackLeavesItsRatingOutOfThePayload() {
        var converter = DefaultDataConverter.newDefaultInstance();
        var view = new FeedbackView(
                new FeedbackRequest("8f3a2c", "Ada Lovelace", "driver-42"),
                FeedbackState.WAITING,
                0,
                null,
                null,
                false,
                PICKUP_TIME.plusSeconds(30),
                PICKUP_TIME.plusSeconds(120));

        var payload = converter.toPayload(view).orElseThrow();
        var json = payload.getData().toStringUtf8();

        for (var key : List.of("stars", "comment", "ratedAt", "reminderSent")) {
            assertFalse(json.contains("\"" + key + "\""), key + " should be left out of " + json);
        }
        // A missing rating reads back as 0 stars: "not rated".
        var readBack = converter.fromPayload(payload, FeedbackView.class, FeedbackView.class);
        assertEquals(view, readBack);
        assertEquals(0, readBack.stars());
    }

    @Test
    void transitionMadeByTheWorkflowLeavesOutItsAction() {
        var converter = DefaultDataConverter.newDefaultInstance();
        var transition = new AllowedTransition(BookingStatus.CANCELLING, BookingStatus.CANCELLED, null);

        var payload = converter.toPayload(transition).orElseThrow();
        var json = payload.getData().toStringUtf8();

        assertFalse(json.contains("\"action\""), "action should be left out of " + json);
        assertEquals(transition, converter.fromPayload(payload, AllowedTransition.class, AllowedTransition.class));
    }

    @Test
    void unknownFieldsAreIgnored() {
        var converter = DefaultDataConverter.newDefaultInstance();
        var request = newRequest(new DemoOptions(true, 3, Duration.ofSeconds(2)));
        var payload = converter.toPayload(request).orElseThrow();

        // Simulates a payload written by a newer version of the contract, with fields this version does not know,
        // both at the top level and inside the nested demo options.
        var newerJson = payload.getData().toStringUtf8()
                .replaceFirst("\\{", "{\"vehicleType\":\"VAN\",")
                .replace("\"demo\":{", "\"demo\":{\"weatherDelay\":true,");
        assertTrue(newerJson.contains("vehicleType") && newerJson.contains("weatherDelay"), newerJson);
        // Same metadata (encoding json/plain), new data: the converter reads it like any payload from history.
        var newerPayload = payload.toBuilder().setData(ByteString.copyFromUtf8(newerJson)).build();

        assertEquals(request, converter.fromPayload(newerPayload, BookingRequest.class, BookingRequest.class));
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
