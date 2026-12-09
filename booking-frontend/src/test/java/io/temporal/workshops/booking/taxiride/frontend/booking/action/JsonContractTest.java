package io.temporal.workshops.booking.taxiride.frontend.booking.action;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class JsonContractTest {
    // Strict on purpose: only the annotation can make the record tolerant.
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @Test
    void rejectedResultLeavesOutDefaultValues() {
        var json = MAPPER.writeValueAsString(ActionResult.rejected("Cannot pick up"));

        assertThat(json).isEqualTo("{\"message\":\"Cannot pick up\"}");
    }

    @Test
    void actionRequestIgnoresUnknownFields() {
        var request = MAPPER.readValue("{\"driverId\":\"driver-42\",\"priority\":\"HIGH\"}", ActionRequest.class);

        assertThat(request).isEqualTo(new ActionRequest("driver-42", null));
    }
}
