# Temporal State Machine Demo

[![CI][ci-badge]][ci-workflow] [![License][license-badge]][license]

[ci-badge]: https://github.com/alexandreroman/temporal-statemachine-demo/actions/workflows/ci.yml/badge.svg
[ci-workflow]: https://github.com/alexandreroman/temporal-statemachine-demo/actions/workflows/ci.yml
[license-badge]: https://img.shields.io/badge/license-Apache--2.0-blue.svg
[license]: LICENSE

A demo of a state machine run as a durable Temporal workflow, with taxi
booking as the use case. A Spring Boot worker runs one durable workflow
per booking, and a small web UI starts, lists, inspects and drives
bookings. It is written for developers discovering Temporal.

![Booking list of the demo, with bookings in several states](.github/app.png)

To run the demo live, follow [DEMO.md](DEMO.md).

## What it shows

| Temporal feature         | What the booking does with it                |
| ------------------------ | -------------------------------------------- |
| Update validators        | Rejects a move the current state forbids     |
| Durable timer            | Cancels a booking with no driver in time     |
| Activity retry policy    | Retries a flaky payment, attempts shown live |
| Event history            | Every step of a booking in the Temporal UI   |
| `cancel` Update + [saga] | Cancels and refunds, compensating in reverse |
| Visibility query         | Finds stuck bookings by `BookingStatus`      |
| Signal                   | Driver ETA: recorded, never answered         |
| Replay on any worker     | A stopped worker loses no booking            |
| Child workflow           | Feedback that outlives the booking           |

[saga]: #saga

Failure injection presets (Happy path, Flaky payment, Supplier rejects,
No driver) trigger each scenario in one click; the form draws a random
customer and ride. *Create 10 random bookings* always deals 6 happy
path, 2 flaky payment, 1 supplier rejects and 1 no driver bookings, in
random order.

## Prerequisites

- Docker with Compose v2.24.4 or later (also usable as Podman's Compose
  provider) and `make`. That is all the Compose stack needs: the images
  build the apps from the sources. `COMPOSE` overrides the command, e.g.
  `make app-up COMPOSE="podman compose"`.
- For dev mode only: JDK 25 (the Maven Wrapper `./mvnw` downloads
  Maven).

Run `make app-up` once while online (for dev mode, `./mvnw install` as
well). After that everything runs offline: the UI
assets come from WebJars, with no CDN and no Node.js.

## Getting Started

```bash
make app-up       # Temporal, 3 workers and the UI, in the background
```

It builds the worker and frontend images from the sources, then starts
Temporal, three workers and the frontend. Run it again after a code
change: the images are rebuilt. Open
<http://localhost:8080>, click **New booking**, pick a preset and
submit. The Temporal UI is on <http://localhost:8233>.

```bash
docker compose logs -f worker  # follow the workers' logs
make app-down                  # remove the stack (wipes every booking)
```

### Dev mode

To work on the code, run the apps on the host with DevTools restart,
and only Temporal in Compose:

```bash
make dev          # Temporal, worker and frontend in one terminal
```

`make dev` first stops the `worker` and `frontend` containers, which
would take the same port 8080 and poll the same task queue; Temporal
and its bookings stay up. To run `make worker` and `make frontend` in
separate terminals instead, stop them yourself first:
`docker compose stop worker frontend`.

## Usage

| Command                         | What it does                              |
| ------------------------------- | ----------------------------------------- |
| `make app-up`                   | Builds and runs Temporal, 3 workers, UI   |
| `make app-down`                 | Removes the stack (wipes every booking)   |
| `docker compose logs -f worker` | Follows the workers' logs and identities  |
| `make infra-up`                 | Starts only Temporal (dev mode)           |
| `make worker`                   | Runs a host worker; run again for another |
| `make frontend`                 | Runs the UI on 8080 (`PORT` overrides it) |
| `make dev`                      | Temporal, host worker and frontend        |
| `make infra-down`               | Same as `make app-down`                   |
| `make test`                     | Runs the tests; no Temporal server needed |
| `make check`                    | Runs the tests and packages the jars      |
| `make build`                    | Builds the worker and frontend jars       |

The dev server keeps its data in memory: removing or restarting its
container wipes every booking.

`make test` includes `BookingWorkflowReplayTest`, which replays recorded
histories (`booking-worker/src/test/resources/histories/`) against the
current workflow code, so a change that breaks running bookings
(non-determinism) fails before it ships. The histories recorded before
the feedback child stay as they are: they prove that bookings completed
without the child still replay. The comment at the top of that class
explains how to record a new history; without a local `temporal` CLI,
prefix its command with `docker compose exec temporal`.

## Configuration

Both apps use the Temporal Spring Boot starter properties
(`spring.temporal.*`). The default profile targets the local dev server
(`127.0.0.1:7233`, namespace `default`). Under Compose, `compose.yaml`
points them at `temporal:7233` through environment variables (Spring
relaxed binding, e.g. `SPRING_TEMPORAL_CONNECTION_TARGET`).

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
    FE -->|start, list, query, update, signal| T[Temporal Service]
    W[booking-worker<br/>workflows + activities] -->|polls taxi-booking| T
    W --> A[Fake supplier, payment,<br/>notification activities]
```

The frontend holds no business rule: it starts workflows, runs visibility
queries, reads one booking with the `view()` Query, sends the operator
actions as Updates and the driver's ETA as the `driverEta` Signal, and
rates a ride through the feedback child's `rate` Update. The transition
table, the timer and the [saga](#saga) all live in the workflow.

The booking workflow exposes:

| Handler            | Kind   | Answer                                    |
| ------------------ | ------ | ----------------------------------------- |
| `view`             | Query  | Live state, never recorded in the history |
| `driverAssigned`   | Update | New status, or refused by its validator   |
| `pickUp`           | Update | New status, or refused by its validator   |
| `dropOff`          | Update | New status, or refused by its validator   |
| `cancel`           | Update | `CANCELLED` once the compensations ran    |
| `driverEta`        | Signal | None: recorded, then applied or ignored   |

An Update is a command: the workflow accepts or refuses it and the caller
gets the answer; a refused Update leaves no trace in the history. A
Signal is a fact notified fire-and-forget: it is always recorded in the
history, never answered, and never changes the booking status.

Once the ride is completed, the booking starts a `FeedbackWorkflow`
child (ID `booking-<id>-feedback`) with the `ABANDON` parent close
policy, waits for it to start, not for its result, and completes. The
child collects the customer's rating on its own: it sends one reminder
after 30 s and closes as `EXPIRED` after 2 minutes without a rating. It
exposes:

| Handler            | Kind   | Answer                                    |
| ------------------ | ------ | ----------------------------------------- |
| `view`             | Query  | State, rating, reminder and deadline      |
| `rate`             | Update | New view, or refused by its validator     |

Once the child has closed, the Temporal server refuses a `rate` Update
before any validator runs; the frontend reads the child's result
(`RATED` or `EXPIRED`) to say why.

| Module             | Description                                            |
| ------------------ | ------------------------------------------------------ |
| `booking-api`      | Contract: workflow interfaces, records, constants      |
| `booking-worker`   | Worker: both workflows, fake activities, tests         |
| `booking-frontend` | Web app (Thymeleaf, Alpine.js, plain CSS), client only |

## Saga

A booking spans two systems the workflow does not own: the taxi supplier
and the payment provider. No transaction covers both, so when a booking
cannot go on, the workflow undoes the steps already done, one by one, in
reverse order: a saga. It uses the Java SDK's `io.temporal.workflow.Saga`.

Each step registers its compensation only once it has succeeded, so a
step that failed or never ran is never undone (simplified from `book()` in
[`BookingWorkflowImpl`][booking-workflow-impl]):

[booking-workflow-impl]: booking-worker/src/main/java/io/temporal/demos/statemachine/worker/workflow/BookingWorkflowImpl.java

```java
var saga = new Saga(new Saga.Options.Builder().build());
activities.reserveWithSupplier(request);
saga.addCompensation(() -> activities.cancelWithSupplier(request));
activities.capturePayment(request);
saga.addCompensation(() -> activities.refundPayment(request));
// Later, when the booking cannot go on:
saga.compensate();  // refund first, then cancel with the supplier
```

Three things trigger the compensations:

- A non-retryable failure of the reservation or the payment, such as the
  supplier rejecting the reservation. A retryable failure (the *Flaky
  payment* preset) never gets there: Temporal retries the activity until
  it succeeds.
- The driver deadline timer firing while the booking is still
  `CONFIRMED`.
- A `cancel` Update, accepted in `REQUESTED`, `CONFIRMED` or
  `DRIVER_ASSIGNED`. One that arrives while an activity runs is honoured
  once that step ends, before the next one starts.

With the *Supplier rejects* preset, the reservation fails before any
compensation is registered: the booking is cancelled with nothing to
undo.

Only the main workflow method calls `saga.compensate()`. The `cancel`
Update handler moves the booking to `CANCELLING` and waits; the main
method sees that status and runs the compensations. A cancel Update and
a failure can therefore never undo the same step twice, and the Update
returns `CANCELLED` only once the compensations ran.

While the booking is `CANCELLING`, the compensations run; then it is
`CANCELLED`. The detail page lists the compensations that ran
(`BookingView.compensations`). In the Temporal UI event history they are
activities like any other, summarised *Refund payment (compensation)*
and *Cancel with supplier (compensation)*.

Compensations being activities, they get the same timeouts and retry
policy as the other steps, and survive a worker crash. The saga itself
is never stored: replay rebuilds it by running the same workflow code,
so a fresh worker registers the same compensations, takes the results
of those already done from the history, and runs the rest.

[DEMO.md](DEMO.md) shows it live in steps
[5](DEMO.md#5-timer-and-compensation) (timer) and
[6](DEMO.md#6-customer-cancel) (customer cancel).

## License

This project is licensed under the Apache-2.0 License — see
[LICENSE](LICENSE) for details.
