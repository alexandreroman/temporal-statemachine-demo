package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import static io.temporal.workshops.booking.taxiride.api.BookingAction.ASSIGN_DRIVER;
import static io.temporal.workshops.booking.taxiride.api.BookingAction.CANCEL;
import static io.temporal.workshops.booking.taxiride.api.BookingAction.DROP_OFF;
import static io.temporal.workshops.booking.taxiride.api.BookingAction.PICK_UP;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CANCELLED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CANCELLING;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.COMPLETED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.CONFIRMED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.DRIVER_ASSIGNED;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.PICKED_UP;
import static io.temporal.workshops.booking.taxiride.api.BookingStatus.REQUESTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import io.temporal.workshops.booking.taxiride.api.AllowedTransition;
import io.temporal.workshops.booking.taxiride.api.BookingAction;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.BookingView;
import io.temporal.workshops.booking.taxiride.api.Transition;
import org.junit.jupiter.api.Test;

class StateDiagramTest {
    private static final Instant AT = Instant.parse("2026-12-09T10:00:00Z");

    /** Same edges, in the same order, as the worker's transition table. */
    private static final List<AllowedTransition> TABLE = List.of(
            new AllowedTransition(REQUESTED, CONFIRMED, null),
            new AllowedTransition(REQUESTED, CANCELLING, CANCEL),
            new AllowedTransition(CONFIRMED, DRIVER_ASSIGNED, ASSIGN_DRIVER),
            new AllowedTransition(CONFIRMED, CANCELLING, CANCEL),
            new AllowedTransition(DRIVER_ASSIGNED, PICKED_UP, PICK_UP),
            new AllowedTransition(DRIVER_ASSIGNED, CANCELLING, CANCEL),
            new AllowedTransition(PICKED_UP, COMPLETED, DROP_OFF),
            new AllowedTransition(CANCELLING, CANCELLED, null));

    @Test
    void mainPathTakesTheFirstRowAndTheCancellationTheSecond() {
        var diagram = StateDiagram.of(confirmedBooking());

        var requested = node(diagram, "REQUESTED");
        var confirmed = node(diagram, "CONFIRMED");
        var cancelling = node(diagram, "CANCELLING");
        var completed = node(diagram, "COMPLETED");
        var cancelled = node(diagram, "CANCELLED");
        var lastColumn = diagram.nodes().stream().mapToInt(StateDiagram.Node::x).max().orElseThrow();
        assertThat(diagram.nodes()).hasSize(7);
        // Rank 0 is the leftmost column.
        assertThat(requested.x()).isLessThan(confirmed.x());
        assertThat(diagram.nodes()).allSatisfy(node -> assertThat(node.x()).isGreaterThanOrEqualTo(requested.x()));
        // Lane 1 is the second row.
        assertThat(cancelling.y()).isGreaterThan(requested.y());
        assertThat(node(diagram, "PICKED_UP").y()).isEqualTo(requested.y());
        assertThat(completed.x()).isEqualTo(lastColumn);
        assertThat(cancelled.x()).isEqualTo(lastColumn);
        assertThat(completed.y()).isEqualTo(requested.y());
        assertThat(cancelled.y()).isEqualTo(cancelling.y());
        assertThat(diagram.width()).isEqualTo(lastColumn + diagram.nodeWidth() + requested.x());
        // No arc along a row: only a thin band above and below the rows.
        assertThat(requested.y()).isLessThan(20);
        assertThat(diagram.height()).isEqualTo(cancelled.y() + diagram.nodeHeight() + requested.y());
    }

    @Test
    void arcAlongARowGetsRoomAboveTheRows() {
        var skip = List.of(
                new AllowedTransition(REQUESTED, CONFIRMED, null),
                new AllowedTransition(CONFIRMED, DRIVER_ASSIGNED, ASSIGN_DRIVER),
                new AllowedTransition(REQUESTED, DRIVER_ASSIGNED, CANCEL));
        var view = new BookingView(null, REQUESTED, null, List.of(), List.of(), null, List.of(), skip);

        var diagram = StateDiagram.of(view);

        var arc = edge(diagram, "REQUESTED", "DRIVER_ASSIGNED");
        var topRow = node(diagram, "REQUESTED").y();
        var topRowWithoutArc = node(StateDiagram.of(confirmedBooking()), "REQUESTED").y();
        assertThat(arc.path()).contains(" C ");
        assertThat(topRow).isGreaterThan(topRowWithoutArc);
        // The label sits above the arc, which sits above the row: both stay inside the diagram.
        assertThat(arc.labelY()).isPositive().isLessThan(topRow);
    }

    @Test
    void arrowsInARowAreStraightAndArrowsToAnotherRowAreCurved() {
        var diagram = StateDiagram.of(confirmedBooking());

        assertThat(edge(diagram, "CONFIRMED", "DRIVER_ASSIGNED").path()).contains(" L ");
        assertThat(edge(diagram, "CONFIRMED", "CANCELLING").path()).contains(" C ");
    }

    @Test
    void cancelledBookingMarksThePathTakenThroughTheCompensations() {
        var view = view(CANCELLED, List.of(),
                new Transition(null, REQUESTED, AT, "Booking requested"),
                new Transition(REQUESTED, CONFIRMED, AT, "Supplier reserved and payment captured"),
                new Transition(CONFIRMED, CANCELLING, AT, "Cancellation requested"),
                new Transition(CANCELLING, CANCELLED, AT, "Compensations done"));

        var diagram = StateDiagram.of(view);

        assertThat(diagram.nodes())
                .filteredOn(StateDiagram.Node::current)
                .extracting(StateDiagram.Node::status)
                .containsExactly("CANCELLED");
        assertThat(diagram.nodes())
                .filteredOn(StateDiagram.Node::visited)
                .extracting(StateDiagram.Node::status)
                .containsExactlyInAnyOrder("REQUESTED", "CONFIRMED", "CANCELLING", "CANCELLED");
        assertThat(diagram.edges())
                .filteredOn(StateDiagram.Edge::taken)
                .extracting(edge -> edge.from() + "->" + edge.to())
                .containsExactlyInAnyOrder("REQUESTED->CONFIRMED", "CONFIRMED->CANCELLING", "CANCELLING->CANCELLED");
        assertThat(diagram.edges()).noneMatch(StateDiagram.Edge::available);
    }

    @Test
    void confirmedBookingOffersTheActionsTheWorkflowAccepts() {
        var diagram = StateDiagram.of(confirmedBooking());

        assertThat(diagram.edges())
                .filteredOn(StateDiagram.Edge::available)
                .extracting(edge -> edge.from() + "->" + edge.to())
                .containsExactly("CONFIRMED->DRIVER_ASSIGNED", "CONFIRMED->CANCELLING");
        assertThat(edge(diagram, "REQUESTED", "CONFIRMED").action()).isNull();
        assertThat(edge(diagram, "CONFIRMED", "CANCELLING").action()).isEqualTo("CANCEL");
    }

    @Test
    void availableArrowsFollowTheWorkflowAnswerNotTheTable() {
        // The table allows CONFIRMED -> CANCELLING, but this workflow only offers ASSIGN_DRIVER right now.
        var view = view(CONFIRMED, List.of(ASSIGN_DRIVER),
                new Transition(null, REQUESTED, AT, "Booking requested"),
                new Transition(REQUESTED, CONFIRMED, AT, "Supplier reserved and payment captured"));

        var diagram = StateDiagram.of(view);

        assertThat(diagram.edges())
                .filteredOn(StateDiagram.Edge::available)
                .extracting(edge -> edge.from() + "->" + edge.to())
                .containsExactly("CONFIRMED->DRIVER_ASSIGNED");
    }

    @Test
    void transitionToItselfArcsBelowTheRowInsideTheDiagram() {
        var selfLoop = List.of(
                new AllowedTransition(REQUESTED, CONFIRMED, null),
                new AllowedTransition(CONFIRMED, CONFIRMED, ASSIGN_DRIVER));
        var view = new BookingView(null, REQUESTED, null, List.of(), List.of(), null, List.of(), selfLoop);

        var diagram = StateDiagram.of(view);

        var loop = edge(diagram, "CONFIRMED", "CONFIRMED");
        var rowBottom = node(diagram, "CONFIRMED").y() + diagram.nodeHeight();
        assertThat(loop.path()).contains(" C ");
        assertThat(loop.labelY()).isGreaterThan(rowBottom).isBetween(0, diagram.height());
    }

    @Test
    void nothingToDrawWithoutAStateMachine() {
        assertThat(StateDiagram.of(null)).isNull();
        assertThat(StateDiagram.of(new BookingView(null, CONFIRMED, null, List.of(), List.of(), null, List.of(), null)))
                .isNull();
        assertThat(StateDiagram.of(
                new BookingView(null, CONFIRMED, null, List.of(), List.of(), null, List.of(), List.of())))
                .isNull();
    }

    // Only termination is promised for a cycle: it has no longest path, so its columns may be oddly spread out.
    @Test
    void cycleLayoutTerminates() {
        var cycle = List.of(
                new AllowedTransition(REQUESTED, CONFIRMED, null),
                new AllowedTransition(CONFIRMED, REQUESTED, null));
        var view = new BookingView(null, REQUESTED, null, List.of(), List.of(), null, List.of(), cycle);

        var diagram = assertTimeoutPreemptively(Duration.ofSeconds(1), () -> StateDiagram.of(view));

        assertThat(diagram.nodes()).hasSize(2);
        assertThat(diagram.edges()).hasSize(2);
    }

    private static BookingView confirmedBooking() {
        return view(CONFIRMED, List.of(ASSIGN_DRIVER, CANCEL),
                new Transition(null, REQUESTED, AT, "Booking requested"),
                new Transition(REQUESTED, CONFIRMED, AT, "Supplier reserved and payment captured"));
    }

    private static BookingView view(BookingStatus status, List<BookingAction> availableActions, Transition... steps) {
        return new BookingView(null, status, null, List.of(steps), List.of(), null, availableActions, TABLE);
    }

    private static StateDiagram.Node node(StateDiagram diagram, String status) {
        return diagram.nodes().stream()
                .filter(node -> node.status().equals(status))
                .findFirst()
                .orElseThrow();
    }

    private static StateDiagram.Edge edge(StateDiagram diagram, String from, String to) {
        return diagram.edges().stream()
                .filter(edge -> edge.from().equals(from) && edge.to().equals(to))
                .findFirst()
                .orElseThrow();
    }
}
