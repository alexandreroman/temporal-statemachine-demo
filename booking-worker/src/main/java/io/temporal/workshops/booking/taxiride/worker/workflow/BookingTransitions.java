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
     * operator. The message lists the actions the booking accepts now rather than the status the rejected action
     * needed: an operator wants to know what to do next, and a required status reads like the workflow's next step.
     * The actions keep their {@link BookingAction} names, the labels of the arrows in the UI's state diagram.
     *
     * @throws IllegalStateException if the transition is not allowed
     */
    static void checkAllowed(BookingStatus current, BookingAction action) {
        if (isAllowed(current, targetOf(action))) {
            return;
        }
        var actionText = describe(action);
        if (current == null) {
            throw new IllegalStateException("Cannot %s: the booking has not started yet".formatted(actionText));
        }
        // CANCELLING accepts no action either, but it is not final: the workflow moves it to CANCELLED on its own.
        if (current == CANCELLING) {
            throw new IllegalStateException("Cannot %s: a cancellation is in progress".formatted(actionText));
        }
        var allowedNow = availableActions(current);
        if (allowedNow.isEmpty()) {
            throw new IllegalStateException("Cannot %s: booking is %s, a final status.".formatted(actionText, current));
        }
        var allowedNames = allowedNow.stream()
                .map(BookingAction::name)
                .toList();
        throw new IllegalStateException("Cannot %s: booking is %s. Allowed now: %s."
                .formatted(actionText, current, String.join(", ", allowedNames)));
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
}
