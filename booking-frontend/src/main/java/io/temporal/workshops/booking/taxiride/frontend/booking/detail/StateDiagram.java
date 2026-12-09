package io.temporal.workshops.booking.taxiride.frontend.booking.detail;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.temporal.workshops.booking.taxiride.api.AllowedTransition;
import io.temporal.workshops.booking.taxiride.api.BookingStatus;
import io.temporal.workshops.booking.taxiride.api.BookingView;
import io.temporal.workshops.booking.taxiride.api.Transition;

/**
 * The booking state machine laid out for the detail page. The graph is the workflow's own transition table, read from
 * the {@code view()} Query: this class only places it on a grid and marks what the booking did and what it can do now.
 * It names no status and decides nothing, so a change to the table in the workflow shows up here unchanged.
 *
 * <p>States are placed in columns (ranks) from left to right, following the transitions, and in rows (lanes) within
 * a column. All coordinates are in SVG user units, the origin being the top-left corner.
 *
 * @param width      width of the whole diagram
 * @param height     height of the whole diagram
 * @param nodeWidth  width of every state box
 * @param nodeHeight height of every state box
 * @param nodes      one box per state
 * @param edges      one arrow per allowed transition
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record StateDiagram(int width, int height, int nodeWidth, int nodeHeight, List<Node> nodes, List<Edge> edges) {
    private static final int NODE_WIDTH = 150;
    private static final int NODE_HEIGHT = 40;
    /** Room between two columns for an action label as long as {@code ASSIGN_DRIVER}. */
    private static final int GAP_X = 120;
    private static final int GAP_Y = 50;
    private static final int MARGIN_X = 40;
    /** Room above and below the rows, enough for the current state's thick outline. */
    private static final int MARGIN_Y = 8;
    /** Room above and below the rows when an arrow arcs along a row: the arc and its label are drawn there. */
    private static final int ARC_MARGIN_Y = 44;
    private static final int ARC_HEIGHT = 32;
    /** Distance from a line to the centre of its label, on the side away from the boxes. */
    private static final int LABEL_OFFSET = 10;

    /**
     * A state box.
     *
     * @param status  status name
     * @param x       left side of the box
     * @param y       top side of the box
     * @param current the booking is in this status
     * @param visited the booking has been in this status
     */
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Node(String status, int x, int y, boolean current, boolean visited) {
    }

    /**
     * An arrow between two state boxes.
     *
     * @param from      source status name
     * @param to        target status name
     * @param action    operator action that requests this transition, {@code null} when only the workflow makes it
     * @param path      SVG path data of the arrow
     * @param labelX    horizontal centre of the action label
     * @param labelY    vertical centre of the action label
     * @param taken     the booking went through this transition
     * @param available the workflow accepts this transition's action right now
     */
    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Edge(
            String from,
            String to,
            String action,
            String path,
            int labelX,
            int labelY,
            boolean taken,
            boolean available) {
    }

    private record Point(int x, int y) {
    }

    private record Route(String path, Point label) {
    }

    /** Lays out the state machine of {@code view}, or returns {@code null} when there is nothing to draw. */
    static StateDiagram of(BookingView view) {
        if (view == null || view.stateMachine() == null || view.stateMachine().isEmpty()) {
            return null;
        }
        var transitions = view.stateMachine();
        var statuses = statusesInOrder(transitions);
        var ranks = ranks(statuses, transitions);
        var lanes = lanes(depthFirstOrder(statuses, transitions), ranks);
        var arcs = transitions.stream()
                .filter(transition -> arcsAlongRow(transition, ranks, lanes))
                .collect(Collectors.toSet());
        var marginY = arcs.isEmpty() ? MARGIN_Y : ARC_MARGIN_Y;

        var positions = new HashMap<BookingStatus, Point>();
        for (var status : statuses) {
            var x = MARGIN_X + ranks.get(status) * (NODE_WIDTH + GAP_X);
            var y = marginY + lanes.get(status) * (NODE_HEIGHT + GAP_Y);
            positions.put(status, new Point(x, y));
        }

        var nodes = statuses.stream()
                .map(status -> toNode(status, positions.get(status), view))
                .toList();
        var edges = transitions.stream()
                .map(transition -> toEdge(transition, positions, arcs, view))
                .toList();

        var columns = 1 + ranks.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        var rows = 1 + lanes.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        var width = 2 * MARGIN_X + columns * NODE_WIDTH + (columns - 1) * GAP_X;
        var height = 2 * marginY + rows * NODE_HEIGHT + (rows - 1) * GAP_Y;
        return new StateDiagram(width, height, NODE_WIDTH, NODE_HEIGHT, nodes, edges);
    }

    /** Every status of the table, in order of first appearance. */
    private static List<BookingStatus> statusesInOrder(List<AllowedTransition> transitions) {
        var statuses = new LinkedHashSet<BookingStatus>();
        for (var transition : transitions) {
            statuses.add(transition.from());
            statuses.add(transition.to());
        }
        return List.copyOf(statuses);
    }

    /**
     * Column of each status: the length of the longest path reaching it from a status nothing leads to. A cycle has
     * no longest path: the relaxation stops after one pass per status, so the layout terminates, though it may be
     * oddly spread out.
     */
    private static Map<BookingStatus, Integer> ranks(
            List<BookingStatus> statuses, List<AllowedTransition> transitions) {
        var ranks = new HashMap<BookingStatus, Integer>();
        for (var status : statuses) {
            ranks.put(status, 0);
        }
        for (var pass = 0; pass < statuses.size(); pass++) {
            var changed = false;
            for (var transition : transitions) {
                if (isLoop(transition)) {
                    continue;
                }
                var candidate = ranks.get(transition.from()) + 1;
                if (candidate > ranks.get(transition.to())) {
                    ranks.put(transition.to(), candidate);
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
        }
        return ranks;
    }

    /**
     * Statuses in depth-first order, following each status's transitions in table order and starting from the
     * statuses nothing leads to. The first transition out of each status is followed to the end before the others,
     * so the main path gets the first row and a side branch (such as a cancellation) the rows below.
     */
    private static List<BookingStatus> depthFirstOrder(
            List<BookingStatus> statuses, List<AllowedTransition> transitions) {
        var targets = new LinkedHashSet<BookingStatus>();
        for (var transition : transitions) {
            if (!isLoop(transition)) {
                targets.add(transition.to());
            }
        }
        var starts = new ArrayList<BookingStatus>();
        for (var status : statuses) {
            if (!targets.contains(status)) {
                starts.add(status);
            }
        }
        // A cycle may leave statuses no start reaches: they start their own walk, in order of first appearance.
        starts.addAll(statuses);

        var visited = new LinkedHashSet<BookingStatus>();
        for (var start : starts) {
            visit(start, transitions, visited);
        }
        return List.copyOf(visited);
    }

    private static void visit(BookingStatus status, List<AllowedTransition> transitions, Set<BookingStatus> visited) {
        if (!visited.add(status)) {
            return;
        }
        for (var transition : transitions) {
            if (transition.from() == status) {
                visit(transition.to(), transitions, visited);
            }
        }
    }

    /** Row of each status: its position within its column, in the given order. */
    private static Map<BookingStatus, Integer> lanes(List<BookingStatus> order, Map<BookingStatus, Integer> ranks) {
        var lanes = new HashMap<BookingStatus, Integer>();
        var rowsUsedByRank = new HashMap<Integer, Integer>();
        for (var status : order) {
            var rank = ranks.get(status);
            var lane = rowsUsedByRank.getOrDefault(rank, 0);
            lanes.put(status, lane);
            rowsUsedByRank.put(rank, lane + 1);
        }
        return lanes;
    }

    private static Node toNode(BookingStatus status, Point position, BookingView view) {
        var visited = view.timeline().stream().anyMatch(transition -> transition.to() == status);
        return new Node(status.name(), position.x(), position.y(), status == view.status(), visited);
    }

    private static Edge toEdge(
            AllowedTransition transition,
            Map<BookingStatus, Point> positions,
            Set<AllowedTransition> arcs,
            BookingView view) {
        var route = route(transition, positions, arcs);
        var action = transition.action();
        // The workflow's own answer, never recomputed here: the page must not guess what the workflow accepts.
        var available = transition.from() == view.status()
                && action != null
                && view.availableActions().contains(action);
        return new Edge(
                transition.from().name(),
                transition.to().name(),
                action == null ? null : action.name(),
                route.path(),
                route.label().x(),
                route.label().y(),
                wasTaken(transition, view.timeline()),
                available);
    }

    private static boolean wasTaken(AllowedTransition transition, List<Transition> timeline) {
        // The first step of the timeline has no source status, so it never matches a transition of the table.
        return timeline.stream().anyMatch(step -> step.from() == transition.from() && step.to() == transition.to());
    }

    private static boolean isLoop(AllowedTransition transition) {
        return transition.from() == transition.to();
    }

    /**
     * Same row, but skipping columns or going backwards (a transition to itself included): a straight line would
     * cross the boxes in between, so the arrow arcs above or below the row.
     */
    private static boolean arcsAlongRow(
            AllowedTransition transition, Map<BookingStatus, Integer> ranks, Map<BookingStatus, Integer> lanes) {
        var sameRow = lanes.get(transition.from()).equals(lanes.get(transition.to()));
        var nextColumn = ranks.get(transition.to()) - ranks.get(transition.from()) == 1;
        return sameRow && !nextColumn;
    }

    /** Draws the arrow of a transition, between two boxes given by their top-left corners. */
    private static Route route(
            AllowedTransition transition, Map<BookingStatus, Point> positions, Set<AllowedTransition> arcs) {
        var source = positions.get(transition.from());
        var target = positions.get(transition.to());
        if (arcs.contains(transition)) {
            return arcAlongRow(source, target);
        }
        if (source.y() != target.y()) {
            return curveToOtherRow(source, target);
        }
        return straightLine(source, target);
    }

    /** Right side of the source to left side of the target. */
    private static Route straightLine(Point source, Point target) {
        var y = source.y() + NODE_HEIGHT / 2;
        var startX = source.x() + NODE_WIDTH;
        var endX = target.x();
        var path = "M %d %d L %d %d".formatted(startX, y, endX, y);
        return new Route(path, new Point((startX + endX) / 2, y - LABEL_OFFSET));
    }

    /** Leaves the bottom (or top, going up) of the source, bends, and enters the left side of the target. */
    private static Route curveToOtherRow(Point source, Point target) {
        var goingDown = target.y() > source.y();
        var start = new Point(source.x() + NODE_WIDTH / 2, goingDown ? source.y() + NODE_HEIGHT : source.y());
        var end = new Point(target.x(), target.y() + NODE_HEIGHT / 2);
        var control1 = new Point(start.x(), end.y());
        var control2 = new Point((start.x() + end.x()) / 2, end.y());
        var middle = cubicMidpoint(start, control1, control2, end);
        return new Route(cubicPath(start, control1, control2, end), new Point(middle.x(), middle.y() - LABEL_OFFSET));
    }

    /** Arcs above the row going forwards, below it going backwards. */
    private static Route arcAlongRow(Point source, Point target) {
        if (target.x() > source.x()) {
            var start = new Point(source.x() + NODE_WIDTH * 3 / 4, source.y());
            var end = new Point(target.x() + NODE_WIDTH / 4, target.y());
            return arc(start, end, source.y() - ARC_HEIGHT, -LABEL_OFFSET);
        }
        var bottom = source.y() + NODE_HEIGHT;
        var start = new Point(source.x() + NODE_WIDTH / 4, bottom);
        var end = new Point(target.x() + NODE_WIDTH * 3 / 4, bottom);
        return arc(start, end, bottom + ARC_HEIGHT, LABEL_OFFSET);
    }

    private static Route arc(Point start, Point end, int controlY, int labelOffset) {
        var control1 = new Point(start.x(), controlY);
        var control2 = new Point(end.x(), controlY);
        var middle = cubicMidpoint(start, control1, control2, end);
        return new Route(cubicPath(start, control1, control2, end), new Point(middle.x(), middle.y() + labelOffset));
    }

    private static String cubicPath(Point start, Point control1, Point control2, Point end) {
        return "M %d %d C %d %d, %d %d, %d %d".formatted(
                start.x(), start.y(), control1.x(), control1.y(), control2.x(), control2.y(), end.x(), end.y());
    }

    /** Point of a cubic Bézier curve at t = 0.5: (P0 + 3 P1 + 3 P2 + P3) / 8. */
    private static Point cubicMidpoint(Point start, Point control1, Point control2, Point end) {
        var x = (start.x() + 3 * control1.x() + 3 * control2.x() + end.x()) / 8;
        var y = (start.y() + 3 * control1.y() + 3 * control2.y() + end.y()) / 8;
        return new Point(x, y);
    }
}
