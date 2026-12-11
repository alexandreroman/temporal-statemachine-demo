package io.temporal.demos.statemachine.frontend.booking.create;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.LinkedHashMap;
import java.util.Map;

import io.temporal.client.WorkflowClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

// The browser never sends such forms (their inputs are required), but a hand-made request must not end in a 500.
class CreationPageControllerTest {
    private final WorkflowClient client = mock(WorkflowClient.class);
    private final MockMvcTester mvc = MockMvcTester.of(new CreationPageController(new CreationService(client)));

    @Test
    void formWithoutPickupTimeIsABadRequest() {
        var result = post(formWithout("pickupTime"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST).hasErrorMessage("Pickup time is required");
        verifyNoInteractions(client);
    }

    @Test
    void formWithoutCustomerNameIsABadRequest() {
        var result = post(formWithout("customerName"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST).hasErrorMessage("Customer name is required");
        verifyNoInteractions(client);
    }

    /** Every field the form sends, except {@code field}. */
    private static Map<String, String> formWithout(String field) {
        var form = new LinkedHashMap<String, String>();
        form.put("customerName", "Bob Durand");
        form.put("pickupAddress", "Central Station");
        form.put("dropoffAddress", "Opera House");
        form.put("pickupTime", "2026-12-09T10:15:00");
        form.put("assignmentLeadTimeSeconds", "60");
        form.put("supplierRejects", "false");
        form.put("paymentTransientFailures", "0");
        form.put("activityLatencyMillis", "500");
        form.remove(field);
        return form;
    }

    private MockMvcTester.MockMvcRequestBuilder post(Map<String, String> form) {
        var request = mvc.post().uri("/bookings").contentType(MediaType.APPLICATION_FORM_URLENCODED);
        form.forEach(request::formField);
        return request;
    }
}
