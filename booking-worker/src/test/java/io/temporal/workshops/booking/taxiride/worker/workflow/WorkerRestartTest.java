package io.temporal.workshops.booking.taxiride.worker.workflow;

import static io.temporal.workshops.booking.taxiride.api.BookingStatus.COMPLETED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CONFIRMED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.DRIVER_ASSIGNED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.PICKED_UP;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.REQUESTED;
import static io.temporal.workshops.booking.taxiride.worker.workflow.BookingTestFixture.awaitStatus;
import static io.temporal.workshops.booking.taxiride.worker.workflow.BookingTestFixture.mockActivities;
import static io.temporal.workshops.booking.taxiride.worker.workflow.BookingTestFixture.newEnvironment;
import static io.temporal.workshops.booking.taxiride.worker.workflow.BookingTestFixture.registerBookingWorkflow;
import static io.temporal.workshops.booking.taxiride.worker.workflow.BookingTestFixture.requestWithPickupIn;
import static io.temporal.workshops.booking.taxiride.worker.workflow.BookingTestFixture.resultOf;
import static io.temporal.workshops.booking.taxiride.worker.workflow.BookingTestFixture.start;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.api.enums.v1.UpdateWorkflowExecutionLifecycleStage;
import io.temporal.api.update.v1.UpdateRef;
import io.temporal.api.workflowservice.v1.PollWorkflowExecutionUpdateRequest;
import io.temporal.client.UpdateOptions;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;
import io.temporal.client.WorkflowUpdateHandle;
import io.temporal.client.WorkflowUpdateStage;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import io.temporal.worker.WorkerOptions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.BookingWorkflow;
import io.temporal.workshops.booking.taxiride.api.Bookings;
import io.temporal.workshops.booking.taxiride.api.Transition;

/**
 * Shows that a booking belongs to the Temporal service, not to the worker that started it.
 *
 * <p>Each {@link WorkerFactory} here stands for one worker process: it polls the task queue and keeps its own cache of
 * running workflows. Shutting a factory down loses that cache, like stopping the JVM; a new factory starts empty, like
 * a fresh JVM. The in-memory test service plays the Temporal server, which keeps every history.
 */
class WorkerRestartTest {
    private static final UpdateWorkflowExecutionLifecycleStage ADMITTED =
            UpdateWorkflowExecutionLifecycleStage.UPDATE_WORKFLOW_EXECUTION_LIFECYCLE_STAGE_ADMITTED;

    private TestWorkflowEnvironment env;
    private WorkflowClient client;
    // Factories created by a test on top of the environment's own one: the environment only closes its own.
    private final List<WorkerFactory> extraFactories = new ArrayList<>();

    @BeforeEach
    void setUp() {
        env = newEnvironment();
        // A worker asks the server to send a workflow's next tasks to its own "sticky" queue, where its cache holds the
        // workflow. When that worker is gone, a real server soon falls back to the shared task queue; the in-memory
        // test service never does. So this first worker, the one the tests stop, does not ask for a sticky queue.
        var noStickyQueue = WorkerOptions.newBuilder()
                .setStickyQueueScheduleToStartTimeout(Duration.ZERO)
                .build();
        registerBookingWorker(env.newWorker(Bookings.TASK_QUEUE, noStickyQueue));
        env.start();
        client = env.getWorkflowClient();
    }

    @AfterEach
    void tearDown() {
        // The environment is closed even when stopping an extra worker fails, so no test leaks its Temporal service.
        try {
            extraFactories.forEach(WorkerFactory::shutdownNow);
            for (var factory : extraFactories) {
                factory.awaitTermination(10, TimeUnit.SECONDS);
                assertThat(factory.isTerminated()).as("extra worker stopped").isTrue();
            }
        } finally {
            env.close();
        }
    }

    @Test
    void aBrandNewWorkerResumesTheBookingFromItsHistory() throws Exception {
        var booking = start(client, requestWithPickupIn(env, Duration.ofHours(1)));
        awaitStatus(booking, CONFIRMED);
        booking.driverAssigned("driver-7");

        // Every worker stops, like Ctrl+C in every terminal: the workflow state cached in their memory is gone.
        var firstWorker = env.getWorkerFactory();
        firstWorker.shutdownNow();
        firstWorker.awaitTermination(10, TimeUnit.SECONDS);
        // awaitTermination() returns silently on timeout: a worker still polling would take the Update below.
        assertThat(firstWorker.isTerminated()).as("first worker stopped").isTrue();

        // The customer gets in while no worker runs. Sending the Update blocks until a worker accepts it, so it is sent
        // from another thread. The server admits it and holds it until a worker comes back.
        var pickUpOptions = UpdateOptions.newBuilder(BookingStatus.class)
                .setUpdateName("pickUp")
                .setUpdateId("pick-up")
                .setWaitForStage(WorkflowUpdateStage.ACCEPTED)
                .build();
        CompletableFuture<WorkflowUpdateHandle<BookingStatus>> pickUp =
                CompletableFuture.supplyAsync(() -> WorkflowStub.fromTyped(booking).startUpdate(pickUpOptions));
        awaitUpdateAdmitted(booking, "pick-up");

        // A brand-new worker with an empty cache: it rebuilds the booking by replaying its history, then applies the
        // pending Update on top of the rebuilt state.
        startExtraWorker();
        assertThat(pickUp.get(30, TimeUnit.SECONDS).getResult()).isEqualTo(PICKED_UP);
        assertThat(booking.dropOff()).isEqualTo(COMPLETED);

        assertThat(resultOf(booking)).isEqualTo(COMPLETED);
        var view = booking.view();
        assertThat(view.timeline())
                .extracting(Transition::to)
                .containsExactly(REQUESTED, CONFIRMED, DRIVER_ASSIGNED, PICKED_UP, COMPLETED);
        // Only the first worker ever saw the driver ID: the new worker found it in the history.
        assertThat(view.driverId()).isEqualTo("driver-7");
    }

    @Test
    void bookingsCompleteWithTwoWorkersOnTheTaskQueue() {
        // Two workers poll the same task queue, like `make worker` in two terminals. Each task goes to whichever
        // worker polls first, so which worker runs which step is not predictable: the test only checks the outcome.
        startExtraWorker();

        var bookings = new ArrayList<BookingWorkflow>();
        for (int i = 0; i < 6; i++) {
            bookings.add(start(client, requestWithPickupIn(env, Duration.ofHours(1))));
        }
        // Every driver is assigned before any result is awaited: waiting for a result lets the test service skip
        // time, and a booking still CONFIRMED would then hit its deadline.
        for (var booking : bookings) {
            awaitStatus(booking, CONFIRMED);
            assertThat(booking.driverAssigned("driver-7")).isEqualTo(DRIVER_ASSIGNED);
        }
        for (var booking : bookings) {
            assertThat(booking.pickUp()).isEqualTo(PICKED_UP);
            assertThat(booking.dropOff()).isEqualTo(COMPLETED);
        }

        assertThat(bookings).allSatisfy(booking -> assertThat(resultOf(booking)).isEqualTo(COMPLETED));
    }

    /** Registers the workflow and fresh activity mocks: each worker process has its own activity instances. */
    private static void registerBookingWorker(Worker worker) {
        registerBookingWorkflow(worker);
        worker.registerActivitiesImplementations(mockActivities());
    }

    /** Starts one more worker process, connected to the same Temporal service. */
    private void startExtraWorker() {
        var factory = WorkerFactory.newInstance(client);
        extraFactories.add(factory);
        registerBookingWorker(factory.newWorker(Bookings.TASK_QUEUE));
        factory.start();
    }

    /**
     * Waits until the server has admitted the Update: received and stored, not yet accepted by any worker. Polling an
     * Update without a wait policy is answered by the server alone, so it works while no worker runs (a Query would
     * block).
     */
    private void awaitUpdateAdmitted(BookingWorkflow booking, String updateId) {
        var workflowId = WorkflowStub.fromTyped(booking).getExecution().getWorkflowId();
        var request = PollWorkflowExecutionUpdateRequest.newBuilder()
                .setNamespace(env.getNamespace())
                .setUpdateRef(UpdateRef.newBuilder()
                        .setWorkflowExecution(WorkflowExecution.newBuilder().setWorkflowId(workflowId))
                        .setUpdateId(updateId))
                .build();
        var service = env.getWorkflowServiceStubs().blockingStub();
        // The Update is unknown (NOT_FOUND) until the sending thread reaches the server. A gRPC deadline is a point
        // in time, so each poll gets its own: a call the server never answers then fails the test instead of hanging.
        await().atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(20))
                .ignoreExceptionsMatching(WorkerRestartTest::isNotFound)
                .until(() -> service.withDeadlineAfter(5, TimeUnit.SECONDS)
                        .pollWorkflowExecutionUpdate(request)
                        .getStage() == ADMITTED);
    }

    private static boolean isNotFound(Throwable error) {
        return error instanceof StatusRuntimeException grpcError
                && grpcError.getStatus().getCode() == Status.Code.NOT_FOUND;
    }
}
