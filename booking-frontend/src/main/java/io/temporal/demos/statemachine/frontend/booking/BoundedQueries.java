package io.temporal.demos.statemachine.frontend.booking;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import io.grpc.Context;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.temporal.client.WorkflowException;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

/**
 * Runs Queries within a short deadline, so a page polling every second learns quickly that no worker answers. Shared
 * by the booking detail page and the feedback card, which both Query workflows that may have no worker to run them.
 *
 * <p>A Query runs inside the workflow, on a worker, even for a closed workflow: the worker replays its history to
 * rebuild the state, then answers.
 */
@Component
public class BoundedQueries {
    /** Shown instead of a Query's answer when no worker answered it. */
    public static final String WORKER_UNAVAILABLE = "Worker unavailable — the Query needs a running worker";

    /** How long a page waits for a Query before reporting the worker as unavailable. */
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(3);

    /** Cancels a Query call when its deadline passes; gRPC needs a scheduler for that. */
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor();

    @PreDestroy
    void shutdown() {
        deadlines.shutdownNow();
    }

    /**
     * Runs {@code query} within {@link #QUERY_TIMEOUT}. A Query that gets no answer is retried by the SDK for up to a
     * minute, so the bound is set on the gRPC {@link Context}: both the call and its retries stop once the deadline
     * passes, and the Query throws a {@link WorkflowException}.
     */
    public <T> T run(Supplier<T> query) {
        var context = Context.current()
                .withDeadlineAfter(QUERY_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS, deadlines);
        var previous = context.attach();
        try {
            return query.get();
        } finally {
            context.detach(previous);
            context.cancel(null);
        }
    }

    /** Whether a Query failed for lack of a worker, rather than for another reason. */
    public static boolean isWorkerUnavailable(WorkflowException exception) {
        // A missing worker shows up either as the query deadline expiring or, once the server has noticed that
        // nobody polls the task queue, as an immediate FAILED_PRECONDITION saying that no poller was seen. The server
        // also answers FAILED_PRECONDITION when the workflow task is failing, after a non-determinism error for
        // instance: a worker is there but cannot run the workflow, so only the poller message means "no worker".
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof StatusRuntimeException grpcError) {
                var status = grpcError.getStatus();
                if (status.getCode() == Status.Code.DEADLINE_EXCEEDED) {
                    return true;
                }
                if (status.getCode() == Status.Code.FAILED_PRECONDITION && mentionsPoller(status.getDescription())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean mentionsPoller(String description) {
        return description != null && description.toLowerCase(Locale.ROOT).contains("poller");
    }

    /** Text a page shows in place of a failed Query's answer. */
    public static String failureMessage(WorkflowException exception) {
        if (isWorkerUnavailable(exception)) {
            return WORKER_UNAVAILABLE;
        }
        return "Query failed: " + reasonOf(exception);
    }

    /**
     * Why the call failed. The SDK's own message only names the workflow; the server's reason, when there is one, is
     * the description of the gRPC status in the cause chain, or else its code, which still says more than the SDK's
     * message.
     */
    private static String reasonOf(WorkflowException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof StatusRuntimeException grpcError) {
                var status = grpcError.getStatus();
                if (status.getDescription() != null) {
                    return status.getDescription();
                }
                return status.getCode().toString();
            }
        }
        return exception.getMessage();
    }
}
