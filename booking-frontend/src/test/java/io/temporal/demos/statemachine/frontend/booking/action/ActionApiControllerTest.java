package io.temporal.demos.statemachine.frontend.booking.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.temporal.demos.statemachine.api.BookingAction;
import io.temporal.demos.statemachine.api.BookingStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

class ActionApiControllerTest {
    private final ActionService actionService = mock(ActionService.class);
    private final MockMvcTester mvc = MockMvcTester.of(new ActionApiController(actionService));

    @Test
    void acceptedUpdateAnswersOkWithTheNewStatus() {
        when(actionService.update("8f3a2c", BookingAction.ASSIGN_DRIVER, new ActionRequest("driver-42", null)))
                .thenReturn(ActionResult.accepted(BookingStatus.DRIVER_ASSIGNED));

        var result = mvc.post()
                .uri("/api/bookings/8f3a2c/ASSIGN_DRIVER")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"driverId\":\"driver-42\"}");

        assertThat(result).hasStatus(HttpStatus.OK).bodyJson().extractingPath("$.status").isEqualTo("DRIVER_ASSIGNED");
    }

    @Test
    void rejectedUpdateAnswersConflictWithTheValidatorMessage() {
        var message = "Cannot pick up: booking is CONFIRMED. Allowed now: ASSIGN_DRIVER, CANCEL.";
        when(actionService.update("8f3a2c", BookingAction.PICK_UP, ActionRequest.EMPTY))
                .thenReturn(ActionResult.rejected(message));

        var result = mvc.post()
                .uri("/api/bookings/8f3a2c/PICK_UP")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");

        assertThat(result).hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.message").isEqualTo(message);
    }

    // The body is optional, since PICK_UP and DROP_OFF take no input: without one, the action is sent with none.
    @Test
    void updateWithoutBodyIsSentWithAnEmptyRequest() {
        when(actionService.update("8f3a2c", BookingAction.DROP_OFF, ActionRequest.EMPTY))
                .thenReturn(ActionResult.accepted(BookingStatus.COMPLETED));

        var result = mvc.post()
                .uri("/api/bookings/8f3a2c/DROP_OFF")
                .contentType(MediaType.APPLICATION_JSON);

        assertThat(result).hasStatus(HttpStatus.OK);
        verify(actionService).update("8f3a2c", BookingAction.DROP_OFF, ActionRequest.EMPTY);
    }

    // A Signal gets no answer from the workflow: the endpoint has nothing to return but "accepted".
    @Test
    void driverEtaIsAcceptedWithAnEmptyBody() {
        var result = mvc.post()
                .uri("/api/bookings/8f3a2c/signals/driverEta")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"minutes\":5}");

        assertThat(result).hasStatus(HttpStatus.ACCEPTED).body().isEmpty();
        verify(actionService).driverEta("8f3a2c", 5);
    }

    // The workflow decides what a negative ETA means, so the endpoint relays it untouched.
    @Test
    void driverEtaRelaysANegativeValue() {
        var result = mvc.post()
                .uri("/api/bookings/8f3a2c/signals/driverEta")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"minutes\":-3}");

        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        verify(actionService).driverEta("8f3a2c", -3);
    }
}
