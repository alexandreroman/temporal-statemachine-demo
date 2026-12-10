# Booking Taxi Ride Workshop

A Temporal workshop built around a taxi ride booking. A Spring Boot worker
runs one durable workflow per booking, and a small web UI starts, lists,
inspects and drives bookings. It is written for Java / Spring Boot teams
who run a hand-rolled booking state machine and want to see, live and in
under 10 minutes, what Temporal changes.

## Features

- **Enforced transitions**: every action is a Temporal Update with a
  validator. An invalid move is rejected with a readable reason before it
  reaches the workflow history.
- **Automatic retries**: a flaky payment is retried with exponential
  backoff. Attempts show up on the booking page, so no `booking_error`
  table is needed.
- **Durable timer**: a booking with no driver before its deadline is
  cancelled automatically, even across worker restarts.
- **Several workers, or none for a while**: any number of workers share
  the bookings. Stop all of them and nothing is lost: the next worker to
  start resumes every booking from its history.
- **Saga compensations**: on cancellation or a missed deadline, the
  payment is refunded and the supplier released, in reverse order. When
  the supplier rejects the booking, nothing was done yet, so nothing is
  undone.
- **Visibility queries**: the list filters bookings with the
  `BookingStatus` search attribute and shows the query it runs, including
  a "stuck bookings" filter.
- **Failure injection presets**: Happy path, Flaky payment, Supplier
  rejects and No driver, one click each.

## Prerequisites

- JDK 25. The Maven Wrapper (`./mvnw`) downloads Maven.
- Docker with Compose (or Podman with a Compose provider) for the
  Temporal dev server.
- `make`.

Run `./mvnw install` and `make infra-up` once while online: they download
every dependency, Maven plugin and the Temporal image the `make` targets
need. After that everything runs offline: the UI assets come from
WebJars, with no CDN and no Node.js.

## Getting Started

Start Temporal, then run each app in its own terminal:

```bash
make infra-up     # Temporal dev server (Compose), UI on http://localhost:8233
make worker       # booking worker
make frontend     # booking UI on http://localhost:8080
```

Open <http://localhost:8080>, click **New booking**, pick a preset and
submit.

`make dev` starts Temporal, then both apps in one terminal. For the demo,
prefer separate terminals, because step 4 stops the workers on their own.

For more workers, run `make worker` again in another terminal, once the
previous one has started: each run builds the worker module with Maven, and
two builds at the same instant break each other. Each worker logs its
identity (`Worker polling the task queue identity="<pid>@<host>"`), the
same value the Temporal UI shows on the events that worker ran.

`make infra-down` removes the Temporal container and every booking with
it (the dev server keeps its data in memory).

## Usage

| Command           | What it does                                         |
| ----------------- | ---------------------------------------------------- |
| `make infra-up`   | Starts Temporal with the `BookingStatus` attribute   |
| `make worker`     | Runs a worker; run it again for one more worker      |
| `make frontend`   | Runs the UI on port 8080 (`PORT` overrides it)       |
| `make dev`        | Temporal, worker and frontend together               |
| `make infra-down` | Removes the Temporal container (wipes every booking) |
| `make test`       | Runs the tests; no Temporal server needed            |
| `make build`      | Builds the worker and frontend jars                  |

### Demo script

1. **Happy path**: create a booking with the *Happy path* preset. Once it
   is `CONFIRMED`, click *Assign driver* (a dialog asks for the driver ID;
   submit it), then *Pick up*, *Drop off*. Then click *Open in Temporal
   UI* and walk through the event history.
2. **Enforced transitions**: create a new booking and click *Pick up*
   first. An error toast says *Rejected by the workflow: Cannot pick up:
   booking is CONFIRMED. Allowed now: ASSIGN_DRIVER, CANCEL.* The history
   has no trace of it.
3. **Retries instead of `booking_error`**: create a booking with the
   *Flaky payment* preset. The pending activity shows the attempt number
   climbing (2, 3, 4) with the last failure; attempt 4 succeeds and the
   booking is `CONFIRMED`.
4. **Several workers, then none**: start a second and a third worker
   (`make worker` in new terminals). Click *Create 10 random bookings*;
   in the Temporal UI, the events of different bookings carry different
   worker identities. Open a `CONFIRMED` booking, then stop every worker
   (Ctrl+C in each terminal). The list still works. The detail page says
   the Query needs a running worker and shows the status, customer and
   pickup time the Temporal server recorded. Click *Assign driver*: the
   toast says the Update is held by the server. Create a *No driver*
   booking too, and wait about 15 s so that its deadline passes while no
   worker runs. Restart a single worker: the held Update is validated,
   then applied (`DRIVER_ASSIGNED`); the *No driver* booking runs, finds
   its deadline already past and cancels with its compensations. Every
   timeline is complete.
5. **Timer and compensation**: create a booking with the *No driver*
   preset. About 10 s later the deadline fires: refund, supplier release,
   `CANCELLED`.
6. **Customer cancel**: cancel a `DRIVER_ASSIGNED` booking (a dialog asks
   for the cancellation reason; submit it). The Update returns `CANCELLED`
   only after the compensations ran. Then try to cancel a booking that is
   already picked up: rejected.
7. **Find stuck bookings**: click *Create 10 random bookings*, wait two
   minutes, open the *Stuck* filter and read the visibility query it runs.

### How this maps to your pains

| Pain today                          | In this demo                        |
| ----------------------------------- | ----------------------------------- |
| Transitions are not enforced        | Update validators reject bad moves  |
| Bookings stuck in a state           | Durable timer cancels at deadline   |
| Retries via a `booking_error` table | Retry policy, attempts shown live   |
| Debugging means log-diving          | Event history in the Temporal UI    |
| Stuck booking: no cancel / refund   | `cancel` Update runs the saga       |
| Finding broken bookings             | Visibility query on `BookingStatus` |

### What survives a stopped worker

| Guaranteed by               | What                                       |
| --------------------------- | ------------------------------------------ |
| Temporal server             | History, timers, retry attempt numbers     |
| Temporal server (in memory) | An Update no worker has accepted yet       |
| The workflow code           | Same state rebuilt by replay on any worker |
| The fake activities         | Failures injected from the attempt number  |

Workers hold no booking state: a new worker rebuilds each booking by
replaying its history. An activity attempt cut short by a stopped worker
is retried after its 10 s start-to-close timeout, so activities run at
least once; a real payment gateway would need an idempotency key, such as
the booking ID.

An Update sent while no worker runs is not in the history yet: the server
holds it in memory until a worker validates it, then records it if
accepted. The dev server keeps everything in memory anyway: restarting or
removing its container wipes every booking.

### Replay test

`BookingWorkflowReplayTest` replays recorded histories
(`booking-worker/src/test/resources/histories/`) against the current
workflow code: a happy path, plus three bookings recorded while every
worker was killed mid-booking and a new worker took over. If a code change
would make running bookings replay differently (non-determinism), the
test fails before the change ships. The comment at the top of that test
class explains how to refresh a history after an intended change; without
a local `temporal` CLI, prefix its command with
`docker compose exec temporal`.

## Configuration

Both apps use the Temporal Spring Boot starter properties
(`spring.temporal.*`). The default profile targets the local dev server
(`127.0.0.1:7233`, namespace `default`).

| Property (prefix `booking.`)    | Description                | Default      |
| ------------------------------- | -------------------------- | ------------ |
| `retry.max-interval` (worker)   | Max wait between retries   | `5s`         |
| `frontend.stuck-after`          | Age of a stuck `CONFIRMED` | `2m`         |
| `frontend.list-limit`           | Rows shown in the list     | `50`         |
| `frontend.temporal-ui-base-url` | Target of the UI link      | local UI [1] |

[1] `http://localhost:8233`, the dev server's Temporal UI.

The frontend's HTTP port comes from `PORT` (default `8080`).

### Temporal Cloud

1. Create the `BookingStatus` search attribute (type Keyword) in your
   Cloud namespace first, for example:

   ```bash
   tcld namespace search-attributes add \
     --namespace your-namespace.your-account \
     --search-attribute "BookingStatus=Keyword"
   ```

2. Set the connection and run both apps with the `cloud` profile:

   ```bash
   export TEMPORAL_ADDRESS=your-namespace.your-account.tmprl.cloud:7233
   export TEMPORAL_NAMESPACE=your-namespace.your-account
   export TEMPORAL_API_KEY=your-api-key
   make worker PROFILES=cloud
   make frontend PROFILES=cloud
   ```

The frontend's Temporal UI link then points to `https://cloud.temporal.io`
(override with `TEMPORAL_UI_BASE_URL`).

## Architecture

```mermaid
graph LR
    UI[Browser] -->|HTTP| FE[booking-frontend<br/>Temporal client]
    FE -->|start, list, query, update| T[Temporal Service]
    W[booking-worker<br/>workflow + activities] -->|polls taxi-booking| T
    W --> A[Fake supplier, payment,<br/>notification activities]
```

The frontend holds no business rule: it starts workflows, runs visibility
queries, reads one booking with the `view()` Query and sends Updates. The
transition table, the timer and the saga all live in the workflow.

| Module             | Description                                            |
| ------------------ | ------------------------------------------------------ |
| `booking-api`      | Contract: workflow interface, records, constants       |
| `booking-worker`   | Worker: `BookingWorkflow`, fake activities, tests      |
| `booking-frontend` | Web app (Thymeleaf, Alpine.js, plain CSS), client only |

## License

This project is licensed under the Apache-2.0 License — see
[LICENSE](LICENSE) for details.
