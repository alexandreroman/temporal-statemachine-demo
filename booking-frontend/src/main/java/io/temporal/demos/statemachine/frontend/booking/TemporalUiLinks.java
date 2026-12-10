package io.temporal.demos.statemachine.frontend.booking;

import org.springframework.web.util.UriComponentsBuilder;

/** Builds the "Open in Temporal UI" links of the pages. */
public final class TemporalUiLinks {
    private TemporalUiLinks() {
    }

    /**
     * URL of a workflow's page in the Temporal UI, e.g.
     * {@code http://localhost:8233/namespaces/default/workflows/booking-8f3a2c}.
     */
    public static String workflowUrl(String temporalUiBaseUrl, String namespace, String workflowId) {
        return UriComponentsBuilder.fromUriString(temporalUiBaseUrl)
                .pathSegment("namespaces", namespace, "workflows", workflowId)
                .toUriString();
    }
}
