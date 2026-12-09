package io.temporal.workshops.booking.taxiride.worker.workflow;

import java.time.Duration;

import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.testing.WorkflowReplayer;
import io.temporal.worker.WorkflowImplementationOptions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import io.temporal.workshops.booking.taxiride.api.Bookings;

/**
 * Replays a recorded history against the current workflow code.
 *
 * <p>Running workflows resume from their history after every deployment. If a code change makes the workflow issue
 * different commands than the ones recorded (a new activity call, a reordered step), replay fails with a
 * non-determinism error and those workflows get stuck. This test catches such a change in CI, before it reaches the
 * workers.
 */
class BookingWorkflowReplayTest {

    /*
     * To produce the history: run the worker against `temporal server start-dev`, complete a happy-path booking from
     * the frontend (assign a driver, pick up, drop off), then export it:
     *
     *   temporal workflow show --workflow-id booking-<id> --output json \
     *       > booking-worker/src/test/resources/histories/happy-path.json
     *
     * and remove the @Disabled annotation.
     */
    @Test
    @Disabled("Needs src/test/resources/histories/happy-path.json, exported from a real happy-path run")
    void happyPathHistoryReplaysWithCurrentCode() throws Exception {
        try (var env = TestWorkflowEnvironment.newInstance()) {
            var worker = env.newWorker(Bookings.TASK_QUEUE);
            var workflowOptions = WorkflowImplementationOptions.newBuilder()
                    .setDefaultActivityOptions(BookingActivityOptions.create(Duration.ofSeconds(1)))
                    .build();
            worker.registerWorkflowImplementationTypes(workflowOptions, BookingWorkflowImpl.class);

            WorkflowReplayer.replayWorkflowExecutionFromResource("histories/happy-path.json", worker);
        }
    }
}
