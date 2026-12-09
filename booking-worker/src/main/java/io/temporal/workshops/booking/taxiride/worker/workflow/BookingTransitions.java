package io.temporal.workshops.booking.taxiride.worker.workflow;

import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CANCELLED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CANCELLING;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.COMPLETED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CONFIRMED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.DRIVER_ASSIGNED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.PICKED_UP;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.REQUESTED;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.temporal.workshops.booking.taxiride.api.AllowedTransition;
import io.temporal.workshops.booking.taxiride.api.BookingAction;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;

/**
 * The booking state machine, defined once. The workflow steps, the Update validators, the actions offered in the UI
 * and the state diagram of the detail page all read this table, so a transition can never be allowed in one place and
 * forbidden in another.
 */
final class BookingTransitions {
    private static final Map<BookingStatus, Set<BookingStatus>> ALLOWED_TARGETS = Map.of(
            REQUESTED, Set.of(CONFIRMED, CANCELLING),
            CONFIRMED, Set.of(DRIVER_ASSIGNED, CANCELLING),
            DRIVER_ASSIGNED, Set.of(PICKED_UP, CANCELLING),
            PICKED_UP, Set.of(COMPLETED),
            CANCELLING, Set.of(CANCELLED),
            COMPLETED, Set.of(),
            CANCELLED, Set.of());

    // Built once, after ALLOWED_TARGETS: static fields are initialised in declaration order.
    private static final List<AllowedTransition> ALL_TRANSITIONS = listAllTransitions();

    private BookingTransitions() {
    }

    /** {@code from} is {@code null} before the workflow records its first status: nothing is allowed yet. */
    static boolean isAllowed(BookingStatus from, BookingStatus to) {
        return from != null && ALLOWED_TARGETS.get(from).contains(to);
    }

    /**
     * Rejects an action that the current status does not accept, with a message meant to be shown as-is to the
     * operator.
     *
     * @throws IllegalStateException if the transition is not allowed
     */
    static void checkAllowed(BookingStatus current, BookingAction action) {
        var target = targetOf(action);
        if (isAllowed(current, target)) {
            return;
        }
        if (current == CANCELLING) {
            throw new IllegalStateException("Cannot %s: a cancellation is in progress".formatted(describe(action)));
        }
        throw new IllegalStateException("Cannot %s: booking is %s, expected %s"
                .formatted(describe(action), current, describeSources(target)));
    }

    /** Actions accepted in the current status, in declaration order. */
    static List<BookingAction> availableActions(BookingStatus current) {
        return Arrays.stream(BookingAction.values())
                .filter(action -> isAllowed(current, targetOf(action)))
                .toList();
    }

    /**
     * Every allowed transition, sources in {@link BookingStatus} declaration order, then targets in the same order.
     * The order is fixed on purpose: {@code Map.of} and {@code Set.of} iterate in an unspecified order that changes
     * between JVM runs, and the UI lays out its diagram in list order.
     */
    static List<AllowedTransition> allTransitions() {
        return ALL_TRANSITIONS;
    }

    private static List<AllowedTransition> listAllTransitions() {
        var transitions = new ArrayList<AllowedTransition>();
        for (var from : BookingStatus.values()) {
            for (var to : BookingStatus.values()) {
                if (isAllowed(from, to)) {
                    transitions.add(new AllowedTransition(from, to, actionLeadingTo(to)));
                }
            }
        }
        return List.copyOf(transitions);
    }

    /** The action whose Update moves the booking to {@code target}, {@code null} when only the workflow does it. */
    private static BookingAction actionLeadingTo(BookingStatus target) {
        return Arrays.stream(BookingAction.values())
                .filter(action -> targetOf(action) == target)
                .findFirst()
                .orElse(null);
    }

    private static BookingStatus targetOf(BookingAction action) {
        return switch (action) {
            case ASSIGN_DRIVER -> DRIVER_ASSIGNED;
            case PICK_UP -> PICKED_UP;
            case DROP_OFF -> COMPLETED;
            case CANCEL -> CANCELLING;
        };
    }

    private static String describe(BookingAction action) {
        return switch (action) {
            case ASSIGN_DRIVER -> "assign a driver";
            case PICK_UP -> "pick up";
            case DROP_OFF -> "drop off";
            case CANCEL -> "cancel";
        };
    }

    /** "DRIVER_ASSIGNED", or "one of REQUESTED, CONFIRMED, DRIVER_ASSIGNED" when several statuses lead to target. */
    private static String describeSources(BookingStatus target) {
        var sources = Arrays.stream(BookingStatus.values())
                .filter(status -> isAllowed(status, target))
                .map(BookingStatus::name)
                .toList();
        if (sources.size() == 1) {
            return sources.getFirst();
        }
        return "one of " + String.join(", ", sources);
    }
}
