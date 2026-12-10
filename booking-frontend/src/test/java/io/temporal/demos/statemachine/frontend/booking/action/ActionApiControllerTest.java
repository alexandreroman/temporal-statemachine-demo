package io.temporal.demos.statemachine.frontend.booking.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

class ActionApiControllerTest {
    private final ActionService actionService = mock(ActionService.class);
    private final MockMvcTester mvc = MockMvcTester.of(new ActionApiController(actionService));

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
