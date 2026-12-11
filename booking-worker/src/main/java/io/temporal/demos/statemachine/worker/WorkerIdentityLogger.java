package io.temporal.demos.statemachine.worker;

import io.temporal.worker.WorkerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import io.temporal.demos.statemachine.api.Bookings;

/**
 * Prints the identity this worker gives Temporal, so each worker (container or terminal) can be matched with the
 * Temporal UI.
 *
 * <p>When several workers poll the same task queue, the server hands each task to whichever worker polls first and
 * records that worker's identity ({@code pid@hostname} by default) on the history events it completes, such as
 * {@code WorkflowTaskStarted} and {@code ActivityTaskStarted}.
 */
@Component
class WorkerIdentityLogger {
    private static final Logger LOGGER = LoggerFactory.getLogger(WorkerIdentityLogger.class);

    private final WorkerFactory workerFactory;

    WorkerIdentityLogger(WorkerFactory workerFactory) {
        this.workerFactory = workerFactory;
    }

    /*
     * The starter starts the WorkerFactory from its own ApplicationReadyEvent listener. Both listeners share the
     * default (lowest) order, so Spring calls them in registration order: the starter's first, then this one.
     */
    @EventListener(ApplicationReadyEvent.class)
    void logIdentity() {
        LOGGER.atInfo()
                .setMessage("Worker polling the task queue")
                .addKeyValue("identity", workerFactory.getWorkflowClient().getOptions().getIdentity())
                .addKeyValue("taskQueue", Bookings.TASK_QUEUE)
                .log();
    }
}
