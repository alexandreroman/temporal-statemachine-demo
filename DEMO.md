# Demo Script

A live walkthrough of the taxi booking demo, in under 10 minutes. Each
step shows how Temporal handles one pain of a hand-rolled state machine.

## Before the demo

While online, run `./mvnw install` and `make infra-up` once: everything
then runs offline. See the [README](README.md#prerequisites) for the
prerequisites.

Open one terminal per process, because step 4 stops the workers on
their own:

```bash
make infra-up     # Temporal dev server, UI on http://localhost:8233
make worker       # booking worker
make frontend     # booking UI on http://localhost:8080
```

Open <http://localhost:8080> and the Temporal UI side by side.

Start each extra worker only once the previous one has started: every
`make worker` builds the worker module with Maven, and two builds at the
same instant break each other. Each worker logs its identity
(`Worker polling the task queue identity="<pid>@<host>"`), the same value
the Temporal UI shows on the events that worker ran.

## Steps

### 1. Happy path

Create a booking with the *Happy path* preset. Once it is `CONFIRMED`,
click *Assign driver* (a dialog asks for the driver ID; submit it), then
*Pick up*, *Drop off*. Click *Open in Temporal UI* and walk through the
event history. Each activity and the driver deadline timer show a summary
in the timeline, and the workflow page shows the current details: its
status and what it is doing or waiting for.

**Shows:** the event history replaces log-diving.

### 2. Enforced transitions

Create a new booking and click *Pick up* first. An error toast says
*Rejected by the workflow: Cannot pick up: booking is CONFIRMED. Allowed
now: ASSIGN_DRIVER, CANCEL.* The history has no trace of it.

**Shows:** an Update validator rejects an invalid move before it reaches
the history.

### 3. Retries instead of an error table

Create a booking with the *Flaky payment* preset. The pending activity
shows the attempt number climbing (2, 3, 4) with the last failure;
attempt 4 succeeds and the booking is `CONFIRMED`.

**Shows:** a retry policy with exponential backoff replaces manual
retries through a `booking_error` table.

### 4. Several workers, then none

1. Start a second and a third worker (`make worker` in new terminals).
2. Click *Create 10 random bookings*. In the Temporal UI, the events of
   different bookings carry different worker identities.
3. Open a `CONFIRMED` booking, then stop every worker (Ctrl+C in each
   terminal). The list still works (check it in another tab). The detail
   page says the Query needs a running worker and shows the status,
   customer and pickup time the Temporal server recorded. The driver
   deadline bar in the hero keeps running down, since the timer lives on
   the server. Keep that page open: the bar relies on values the page
   read before the workers stopped, so a reload loses it. Once the
   deadline passes, the bar stays empty and the workflow decides what
   happens when a worker returns.
4. Click *Assign driver*: the toast says the Update is held by the
   server.
5. Create a *No driver* booking too, and wait about 15 s so that its
   deadline passes while no worker runs.
6. Restart a single worker. The held Update is validated, then applied
   (`DRIVER_ASSIGNED`). The *No driver* booking runs, finds its deadline
   already past and cancels with its compensations. Every timeline is
   complete.

**Shows:** workers hold no booking state; any worker resumes every
booking from its history.

### 5. Timer and compensation

Create a booking with the *No driver* preset. The bar in the hero counts
down the driver deadline timer; about 10 s later it fires: refund,
supplier release, `CANCELLED`.

**Shows:** a durable timer ends a booking that would otherwise stay
stuck, and the saga undoes what was done, in reverse order.

### 6. Customer cancel

Cancel a `DRIVER_ASSIGNED` booking (a dialog asks for the cancellation
reason; submit it). The Update returns `CANCELLED` only after the
compensations ran. Then try to cancel a booking that is already picked
up: rejected.

**Shows:** a stuck or unwanted booking can be cancelled and refunded.

### 7. Find stuck bookings

Click *Create 10 random bookings*, wait two minutes, open the *Stuck*
filter and read the visibility query it runs.

**Shows:** a visibility query on the `BookingStatus` search attribute
finds broken bookings without a database query.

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

`make infra-down` removes the Temporal container. The dev server keeps
its data in memory, so this wipes every booking; `make infra-up` starts
a clean one.
