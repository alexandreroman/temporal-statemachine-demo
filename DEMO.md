# Demo Script

A live walkthrough of the taxi booking demo, in under 10 minutes. Each
step shows one Temporal feature at work in the booking workflow.

## Before the demo

While online, run `make app-up` once: the images are then built and
everything runs offline. See the
[README](README.md#prerequisites) for the prerequisites.

Start the stack (in the background), then follow the workers' logs in
a second terminal:

```bash
make app-up                    # Temporal, 3 workers, UI on :8080
docker compose logs -f worker  # what each worker runs
```

Open <http://localhost:8080> and the Temporal UI
(<http://localhost:8233>) side by side.

Each worker logs its identity
(`Worker polling the task queue identity="<pid>@<host>"`), the same value
the Temporal UI shows on the events that worker ran. In a container the
host is the container ID, so the three workers show three identities;
Compose prefixes each log line with the replica name (`worker-1`, ...).

## Steps

### 1. Happy path

Create a booking with the *Happy path* preset. Once it is `CONFIRMED`,
click *Assign driver* (a dialog asks for the driver ID; submit it), then
*Pick up*, *Drop off*. Click *Open in Temporal UI* and walk through the
event history. Each activity and the driver deadline timer show a summary
in the timeline, and the workflow page shows the current details: its
status and what it is doing or waiting for.

**Shows:** the event history records every step of a booking, with its
inputs, results and timings.

### 2. Enforced transitions

Create a new booking and click *Pick up* first. An error toast says
*Rejected by the workflow: Cannot pick up: booking is CONFIRMED. Allowed
now: ASSIGN_DRIVER, CANCEL.* The history has no trace of it.

**Shows:** an Update validator rejects an invalid move before it reaches
the history.

### 3. Automatic retries

Create a booking with the *Flaky payment* preset. The pending activity
shows the attempt number climbing (2, 3, 4) with the last failure;
attempt 4 succeeds and the booking is `CONFIRMED`.

**Shows:** a retry policy with exponential backoff retries a failed
activity on its own, with no retry code in the workflow.

### 4. Several workers, then none

1. Three workers are already running (`docker compose ps worker`).
2. Click *Create 10 random bookings*. In the Temporal UI, the events of
   different bookings carry different worker identities.
3. Open a `CONFIRMED` booking, then stop every worker
   (`docker compose stop worker`). The list still works (check it in
   another tab). The detail page says the Query needs a running worker
   and shows the status, customer and pickup time the Temporal server
   recorded. The driver
   deadline bar in the hero keeps running down, since the timer lives on
   the server. Keep that page open: the bar relies on values the page
   read before the workers stopped, so a reload loses it. Once the
   deadline passes, the bar stays empty and the workflow decides what
   happens when a worker returns.
4. Click *Assign driver*: the toast says the Update is held by the
   server.
5. Create a *No driver* booking too, and wait about 15 s so that its
   deadline passes while no worker runs.
6. Restart a single worker
   (`docker compose up -d --scale worker=1 worker`). The held Update is
   validated, then applied (`DRIVER_ASSIGNED`). The *No driver* booking
   runs, finds its deadline already past and cancels with its
   compensations. Every timeline is complete.

**Shows:** workers hold no booking state; any worker resumes every
booking from its history.

### 5. Timer and compensation

Create a booking with the *No driver* preset. The bar in the hero counts
down the driver deadline timer; about 10 s later it fires: refund,
supplier release, `CANCELLED`.

**Shows:** a durable timer ends a booking that would otherwise stay
stuck, and the [saga](README.md#saga) undoes what was done, in reverse
order.

### 6. Customer cancel

Cancel a `DRIVER_ASSIGNED` booking (a dialog asks for the cancellation
reason; submit it). The Update returns `CANCELLED` only after the
compensations ran. Then try to cancel a booking that is already picked
up: rejected.

**Shows:** an Update answers only once the workflow has run the
compensations of the [saga](README.md#saga), in reverse order: the
caller gets the final `CANCELLED`.

### 7. Find stuck bookings

Click *Create 10 random bookings*, wait two minutes, open the *Stuck*
filter and read the visibility query it runs. Every batch holds 6 happy
path, 2 flaky payment, 1 supplier rejects and 1 no driver bookings: the
last two are already `CANCELLED`, the eight others stay `CONFIRMED` and
show up as stuck. Open *Stuck* before the fourth minute: the confirmed
bookings miss their driver deadline 4 to 14 minutes after creation and
get cancelled.

**Shows:** a visibility query on the `BookingStatus` search attribute
finds stuck bookings across every workflow on the Temporal server.

### 8. Signal vs Update

1. Assign a driver to a `CONFIRMED` booking, then click *Send driver
   ETA* and submit 5 minutes. The toast only says the Signal was sent:
   no answer comes back. The timeline shows a *Signal driverEta* entry
   and the summary shows the ETA next to the driver.
2. Send another ETA from outside the app: in the Temporal UI, *Send
   Signal* on the workflow page (name `driverEta`, input `3`), or from a
   terminal, through the Temporal CLI of the dev server container:

   ```bash
   docker compose exec temporal \
     temporal workflow signal --workflow-id booking-<id> \
     --name driverEta --input 3
   ```

3. Click *Pick up*, then send an ETA again. The call succeeds, but the
   timeline marks the Signal as ignored and the status stays
   `PICKED_UP`.
4. In the Temporal UI history, the ignored Signal still has its
   `WorkflowExecutionSignaled` event. Compare with the *Pick up* refused
   in step 2: an Update the validator rejects leaves no event at all.

Every Signal adds an event to the history. A long-lived workflow that
receives many of them (a position every second, say) would grow its
history toward Temporal's limits; it would use Continue-As-New to start
a fresh history that carries its state over, and would cap the list of
Signals it keeps in its state.

**Shows:** an Update is a command the workflow accepts or refuses, with
an answer; a Signal is a fact notified fire-and-forget: always recorded,
never answered, and the workflow decides whether to use it.

### 9. Child workflow outlives its booking

Each completed ride starts a feedback child workflow that waits for the
customer's rating: it sends one reminder 30 s after the drop-off and
closes 2 minutes after it. Each child counts its own 2 minutes from its
own drop-off, so finish each ride when the step reaches it. Create three
*Happy path* bookings and wait until they are `CONFIRMED`.

1. Finish the first booking (*Assign driver*, *Pick up*, *Drop off*):
   it is the ride left unrated, and its window runs down during the rest
   of the step. It shows `COMPLETED` and a *Rate the ride* card: state
   `WAITING`, the deadline counting down, and when the reminder is due
   (or that it was sent).
2. In the Temporal UI, the booking is *Completed* while
   `booking-<id>-feedback` is *Running*. The booking history has a
   `MarkerRecorded` event, the version marker of `Workflow.getVersion`
   (bookings recorded before the feedback child replay without it and
   start no child), then `StartChildWorkflowExecutionInitiated` and
   `ChildWorkflowExecutionStarted`, then completes: the booking waits for
   the child to start, not for its result. The booking's *Relationships*
   tab links to the child, and the child's page links back to its parent.
3. Finish the second booking, then click *Rate the ride* and send the
   rating. The card shows `RATED` and the child's execution `Completed`.
   Click *Try rating anyway*: the toast says *Rating refused: Ride
   already rated*.
4. Finish the third booking, then rate it from a terminal, through the
   Temporal CLI of the dev server container, and query it:

   ```bash
   docker compose exec temporal \
     temporal workflow update execute \
     --workflow-id booking-<id>-feedback \
     --name rate --input 4 --input '"Smooth ride"'
   docker compose exec temporal \
     temporal workflow query \
     --workflow-id booking-<id>-feedback --name view
   ```

5. Back on the first booking: its card says the reminder was sent, and
   the child's history shows the *Remind customer to rate the ride*
   activity. Once its 2 minutes are up, the child closes as `EXPIRED`.
   Click *Try rating anyway*: *Rating refused: Feedback window closed*.
   The server refuses an Update on a closed workflow before any workflow
   code runs; the frontend reads the child's result to tell why.
6. Find a booking's child with a visibility query, from a terminal or in
   the search box of the Temporal UI's workflow list:

   ```bash
   docker compose exec temporal \
     temporal workflow list --query "ParentWorkflowId='booking-<id>'"
   ```

The booking starts the child with the `ABANDON` parent close policy, so
the child keeps running once the booking completes; with the default,
`TERMINATE`, it would stop with its parent. Use a child workflow for
work with its own ID, history, duration and close policy. To organise
the code of one workflow, activities and plain methods are enough.

**Shows:** a child workflow has a lifecycle of its own: it runs on after
its parent completes, waits for a person with a durable timer, and
closes rated or expired.

## What survives a stopped worker

Use this table to explain step 4:

| Guaranteed by               | What                                       |
| --------------------------- | ------------------------------------------ |
| Temporal server             | History, timers, retry attempt numbers     |
| Temporal server (in memory) | An Update no worker has accepted yet       |
| The workflow code           | Same state rebuilt by replay on any worker |
| The fake activities         | Failures injected from the attempt number  |

An activity attempt cut short by a stopped worker is retried after its
10 s start-to-close timeout, so activities run at least once; a real
payment gateway would need an idempotency key, such as the booking ID.

An Update sent while no worker runs is not in the history yet: the server
holds it in memory until a worker validates it, then records it if
accepted. A Signal sent meanwhile (*Send driver ETA*) is different: the
server writes it to the history at once and the call returns; once a
worker is back, the workflow applies it or ignores it.

## Reset

`make app-down` removes the stack. The dev server keeps its data in
memory, so this wipes every booking; `make app-up` starts a clean one,
with three workers again.

## Dev mode

To present from the code, see the [README](README.md#dev-mode). Step 4
needs one terminal per process, because it stops the workers on their
own: `make dev` runs the worker and the frontend together, and Ctrl+C
stops both. Run `docker compose stop worker frontend` first (Temporal
and its bookings stay up), then:

```bash
make infra-up     # Temporal dev server, if not running yet
make frontend     # booking UI on http://localhost:8080
make worker       # booking worker; again in new terminals for more
```

Start each extra worker only once the previous one has started: every
`make worker` builds the worker module with Maven, and two builds at the
same instant break each other. Step 4 then stops the workers with
Ctrl+C in each terminal and restarts one with `make worker`.
