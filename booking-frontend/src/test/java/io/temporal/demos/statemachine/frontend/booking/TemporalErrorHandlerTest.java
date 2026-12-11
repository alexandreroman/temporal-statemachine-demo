package io.temporal.demos.statemachine.frontend.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import io.grpc.Status;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class TemporalErrorHandlerTest {
    private static final WorkflowExecution EXECUTION =
            WorkflowExecution.newBuilder().setWorkflowId("booking-8f3a2c").build();

    @Test
    void unknownOrClosedWorkflowIsNotFound() {
        var result = call(new WorkflowNotFoundException(EXECUTION, "BookingWorkflow", null));

        assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(result).bodyJson().extractingPath("$.detail")
                .isEqualTo("Workflow booking-8f3a2c not found, or already closed");
    }

    @Test
    void unreachableServerIsServiceUnavailable() {
        var result = call(serviceException(Status.UNAVAILABLE.withDescription("io exception")));

        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.title").isEqualTo("Temporal service unavailable");
    }

    // The list calls visibility without a workflow stub: the gRPC error comes unwrapped.
    @Test
    void expiredDeadlineIsServiceUnavailable() {
        var result = call(Status.DEADLINE_EXCEEDED.asRuntimeException());

        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }

    // On Temporal Cloud, the BookingStatus search attribute must be declared on the namespace: retrying won't help.
    @Test
    void refusedCallIsBadGatewayWithTheServerMessage() {
        var result = call(serviceException(
                Status.INVALID_ARGUMENT.withDescription("BookingStatus is not a valid search attribute")));

        assertThat(result).hasStatus(HttpStatus.BAD_GATEWAY);
        assertThat(result).bodyJson().extractingPath("$.title").isEqualTo("Temporal call failed");
        assertThat(result).bodyJson().extractingPath("$.detail")
                .isEqualTo("INVALID_ARGUMENT: BookingStatus is not a valid search attribute");
    }

    @Test
    void deniedCallIsBadGateway() {
        var result = call(Status.PERMISSION_DENIED.asRuntimeException());

        assertThat(result).hasStatus(HttpStatus.BAD_GATEWAY);
    }

    private static WorkflowServiceException serviceException(Status status) {
        return new WorkflowServiceException(EXECUTION, "BookingWorkflow", status.asRuntimeException());
    }

    /** Calls an endpoint that throws {@code failure}, with the handler installed as in the application. */
    private static MockMvcTester.MockMvcRequestBuilder call(RuntimeException failure) {
        var mvc = MockMvcTester.of(
                List.of(new FailingController(failure)),
                builder -> builder.setControllerAdvice(new TemporalErrorHandler()).build());
        return mvc.get().uri("/fail");
    }

    @RestController
    static class FailingController {
        private final RuntimeException failure;

        FailingController(RuntimeException failure) {
            this.failure = failure;
        }

        @GetMapping("/fail")
        void fail() {
            throw failure;
        }
    }
}
