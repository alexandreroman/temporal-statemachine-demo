package io.temporal.demos.statemachine.frontend.booking.feedback;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.temporal.demos.statemachine.api.FeedbackView;

/**
 * What the "Rate the ride" card of the detail page shows about a booking's feedback child workflow.
 *
 * @param feedbackWorkflowId ID of the child workflow, as the booking's view reports it
 * @param executionStatus    Temporal execution status of the child, from {@code describe()}: {@code Running} while it
 *                           waits for a rating, {@code Completed} once rated or expired
 * @param view               the child's state from its {@code view()} Query, {@code null} when the Query failed
 * @param viewError          why the Query failed, {@code null} when it succeeded
 * @param temporalUiUrl      link to the child workflow in the Temporal UI
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record FeedbackDetail(
        String feedbackWorkflowId,
        String executionStatus,
        FeedbackView view,
        String viewError,
        String temporalUiUrl) {
}
