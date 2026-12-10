package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class JsonContractTest {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void stateDiagramLeavesOutDefaultValues() {
        var node = new StateDiagram.Node("CONFIRMED", 310, 8, false, false);
        var edge = new StateDiagram.Edge("CANCELLING", "CANCELLED", null, "M 1 2 L 3 4", 0, 0, false, false);

        assertThat(MAPPER.writeValueAsString(node)).isEqualTo("{\"status\":\"CONFIRMED\",\"x\":310,\"y\":8}");
        assertThat(MAPPER.writeValueAsString(edge))
                .isEqualTo("{\"from\":\"CANCELLING\",\"to\":\"CANCELLED\",\"path\":\"M 1 2 L 3 4\"}");
    }

    @Test
    void bookingDetailWithoutViewCarriesWhatTheServerRecorded() {
        var detail = new BookingDetail(
                "Running",
                BookingStatus.CONFIRMED,
                "Bob Durand",
                Instant.parse("2026-12-09T10:15:30Z"),
                List.of(),
                null,
                "Worker unavailable",
                true,
                null,
                "http://ui",
                null);

        assertThat(MAPPER.writeValueAsString(detail)).isEqualTo("{\"executionStatus\":\"Running\","
                + "\"recordedStatus\":\"CONFIRMED\",\"customerName\":\"Bob Durand\","
                + "\"pickupTime\":\"2026-12-09T10:15:30Z\",\"viewError\":\"Worker unavailable\","
                + "\"workerUnavailable\":true,\"temporalUiUrl\":\"http://ui\"}");
    }
}
