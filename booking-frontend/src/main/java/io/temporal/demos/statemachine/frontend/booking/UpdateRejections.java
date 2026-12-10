package io.temporal.demos.statemachine.frontend.booking;

import io.temporal.client.WorkflowUpdateException;
import io.temporal.failure.ApplicationFailure;

/** Reads why a workflow refused an Update. Shared by the booking actions and the ride rating. */
public final class UpdateRejections {
    private UpdateRejections() {
    }

    /**
     * Extracts the validator's message from a rejected Update. The exception thrown by the validator reaches the
     * client as an {@link ApplicationFailure} somewhere in the cause chain; its original message is the text the
     * validator wrote, without the type prefix Temporal adds to {@code getMessage()}.
     */
    public static String messageOf(WorkflowUpdateException exception) {
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ApplicationFailure failure) {
                return failure.getOriginalMessage();
            }
        }
        return exception.getMessage();
    }
}
