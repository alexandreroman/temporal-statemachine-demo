package io.temporal.demos.statemachine.worker.workflow;

import java.time.Duration;

import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.testing.WorkflowReplayer;
import io.temporal.worker.WorkflowImplementationOptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.temporal.demos.statemachine.api.Bookings;

/**
 * Replays recorded histories against the current workflow code.
 *
 * <p>Running workflows resume from their history after every deployment. If a code change makes the workflow issue
 * different commands than the ones recorded (a new activity call, a reordered step), replay fails with a
 * non-determinism error and those workflows get stuck. This test catches such a change in CI, before it reaches the
 * workers.
 *
 * <p>The feedback child outlives its booking, so its histories are replayed too: a non-deterministic change to
 * FeedbackWorkflowImpl would leave every feedback still waiting for a rating stuck.
 *
 * <p>Replay is also exactly what a worker does when it picks up a booking another worker started. Three of the
 * histories were recorded while every worker was killed mid-booking and a new worker took over, so they also prove
 * that the workflow resumes deterministically on a different worker than the one that started it.
 */
class BookingWorkflowReplayTest {
    /*
     * Every history comes from a real booking run against the Temporal dev server:
     *
     * - happy-path: assign a driver, pick up, drop off, all on a single worker.
     * - worker-crash-during-cancellation: driver assigned, then cancelled; every worker was killed while the
     *   compensations ran, and a fresh worker finished them (refundPayment, then cancelWithSupplier).
     * - update-while-no-worker: booking confirmed, every worker killed, then a driverAssigned Update sent while no
     *   worker ran; the server held it until a fresh worker accepted it and the ride completed.
     * - deadline-while-no-worker: payment retried, every worker killed, and the driver deadline expired while no
     *   worker ran; a fresh worker saw the fired timer and cancelled with compensations. Its tasks ran on three
     *   different workers.
     * - happy-path-with-feedback: the happy path once the booking starts its feedback child: the version marker of
     *   Workflow.getVersion("feedback-child"), the child's start, then the booking completes.
     * - feedback-reminded-then-expired: a feedback child left unrated; the reminder timer fired, RemindToRate ran,
     *   then the rating deadline expired (EXPIRED).
     * - feedback-rated: a feedback child rated from the UI with the rate Update before the reminder; the Update
     *   cancelled the reminder timer (RATED).
     *
     * The identities in the files are anonymised: worker@demo (the single worker of both happy paths and both
     * feedbacks), worker-1@demo, worker-2@demo, ... stand for the worker processes, frontend@demo for the web app.
     *
     * When this test fails after an intended workflow change, protect the workflows already running (for example with
     * Workflow.getVersion) rather than just re-recording. The feedback child is such a change: the completed-path
     * histories recorded before it (happy-path, update-while-no-worker) have no version marker, and
     * BookingWorkflowImpl.startFeedback skips the child for them. Keep those two files as they are: they are the only
     * test of the DEFAULT_VERSION branch. Once a change is safe, record its scenario against the dev server into a new
     * file, rather than overwriting an existing one:
     *
     *   temporal workflow show --workflow-id booking-<id> --output json \
     *       > booking-worker/src/test/resources/histories/<name>.json
     *
     * (a feedback child has its own history, under the workflow ID booking-<id>-feedback), then replace the
     * `<pid>@<hostname>` identities (also found in the sticky task queue names) as above.
     */
    @ParameterizedTest
    @ValueSource(strings = {
        "happy-path.json",
        "worker-crash-during-cancellation.json",
        "update-while-no-worker.json",
        "deadline-while-no-worker.json",
        "happy-path-with-feedback.json",
        "feedback-reminded-then-expired.json",
        "feedback-rated.json"
    })
    void historyReplaysWithCurrentCode(String historyFile) throws Exception {
        try (var env = TestWorkflowEnvironment.newInstance()) {
            var worker = env.newWorker(Bookings.TASK_QUEUE);
            var workflowOptions = WorkflowImplementationOptions.newBuilder()
                    .setDefaultActivityOptions(BookingActivityOptions.create(Duration.ofSeconds(1)))
                    .build();
            // The replayer runs the implementation matching the workflow type recorded in the history.
            worker.registerWorkflowImplementationTypes(
                    workflowOptions, BookingWorkflowImpl.class, FeedbackWorkflowImpl.class);

            WorkflowReplayer.replayWorkflowExecutionFromResource("histories/" + historyFile, worker);
        }
    }
}
