package io.temporal.demos.statemachine.worker;

import java.time.Duration;

import io.temporal.activity.ActivityExecutionContext;
import io.temporal.common.interceptors.ActivityInboundCallsInterceptor;
import io.temporal.common.interceptors.ActivityInboundCallsInterceptorBase;
import io.temporal.common.interceptors.WorkerInterceptorBase;
import io.temporal.failure.TemporalFailure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Logs the start and the end of every activity attempt with the identity of the worker that runs it.
 *
 * <p>A worker interceptor is a hook the Temporal SDK calls around the code it runs on this worker: here, around each
 * activity execution, like a servlet filter around a request. It is the one place that sees every activity, so the
 * activity code stays focused on its side effect. Several workers poll the same task queue, and the server hands each
 * attempt to whichever worker polls first: any attempt, including a retry after a worker died, can land on any of
 * them. These lines tell which worker (container or terminal) ran it, matching the identity the Temporal UI shows on
 * {@code ActivityTaskStarted}.
 *
 * <p>The starter registers every {@code WorkerInterceptor} bean on the workers it creates, so {@code @Component} is
 * enough. The class is public because the workflow tests, in another package, register it on their test worker.
 */
@Component
public class ActivityLoggingInterceptor extends WorkerInterceptorBase {
    private static final Logger LOGGER = LoggerFactory.getLogger(ActivityLoggingInterceptor.class);

    /** Called once per activity attempt: wraps the SDK's own invoker, passed as {@code next}. */
    @Override
    public ActivityInboundCallsInterceptor interceptActivity(ActivityInboundCallsInterceptor next) {
        return new LoggingActivityInboundCallsInterceptor(next);
    }

    /** Must stay transparent: returns the activity's result unchanged and rethrows the very same exception. */
    private static final class LoggingActivityInboundCallsInterceptor extends ActivityInboundCallsInterceptorBase {
        private ActivityExecutionContext context;

        LoggingActivityInboundCallsInterceptor(ActivityInboundCallsInterceptor next) {
            super(next);
        }

        @Override
        public void init(ActivityExecutionContext context) {
            this.context = context;
            super.init(context);
        }

        @Override
        public ActivityOutput execute(ActivityInput input) {
            var info = context.getInfo();
            // The client this worker polls with carries the identity it reports to Temporal. Reading it from the
            // activity context avoids injecting the WorkflowClient bean, which is built from this interceptor.
            var worker = context.getWorkflowClient().getOptions().getIdentity();
            LOGGER.atInfo()
                    .setMessage("Activity started")
                    .addKeyValue("worker", worker)
                    .addKeyValue("activity", info.getActivityType())
                    .addKeyValue("workflowId", info.getWorkflowId())
                    .addKeyValue("attempt", info.getAttempt())
                    .log();
            var startNanos = System.nanoTime();
            try {
                var output = super.execute(input);
                LOGGER.atInfo()
                        .setMessage("Activity completed")
                        .addKeyValue("worker", worker)
                        .addKeyValue("activity", info.getActivityType())
                        .addKeyValue("workflowId", info.getWorkflowId())
                        .addKeyValue("attempt", info.getAttempt())
                        .addKeyValue("durationMs", millisSince(startNanos))
                        .log();
                return output;
            } catch (RuntimeException e) {
                // No stack trace: the activity already logs the business reason, and the Temporal UI keeps the
                // failure of each attempt.
                LOGGER.atWarn()
                        .setMessage("Activity failed")
                        .addKeyValue("worker", worker)
                        .addKeyValue("activity", info.getActivityType())
                        .addKeyValue("workflowId", info.getWorkflowId())
                        .addKeyValue("attempt", info.getAttempt())
                        .addKeyValue("durationMs", millisSince(startNanos))
                        .addKeyValue("error", messageOf(e))
                        .log();
                throw e;
            }
        }

        private static long millisSince(long startNanos) {
            return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
        }

        /** Temporal failures prefix their message with their type and flags; the original message reads better. */
        private static String messageOf(RuntimeException e) {
            if (e instanceof TemporalFailure failure) {
                return failure.getOriginalMessage();
            }
            return e.getMessage();
        }
    }
}
