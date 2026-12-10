# Temporal State Machine Demo

[![CI][ci-badge]][ci-workflow] [![License][license-badge]][license]

[ci-badge]: https://github.com/alexandreroman/temporal-statemachine-demo/actions/workflows/ci.yml/badge.svg
[ci-workflow]: https://github.com/alexandreroman/temporal-statemachine-demo/actions/workflows/ci.yml
[license-badge]: https://img.shields.io/badge/license-Apache--2.0-blue.svg
[license]: LICENSE

A demo of how Temporal replaces a hand-rolled state machine, with taxi
booking as the use case. A Spring Boot worker runs one durable workflow
per booking, and a small web UI starts, lists, inspects and drives
bookings. It is written for developers discovering Temporal.

![Booking list of the demo, with bookings in several states](.github/app.png)

To run the demo live, follow [DEMO.md](DEMO.md).

## What it shows

| Hand-rolled state machine           | With Temporal                       |
| ----------------------------------- | ----------------------------------- |
| Transitions are not enforced        | Update validators reject bad moves  |
| Bookings stuck in a state           | Durable timer cancels at deadline   |
| Retries via a `booking_error` table | Retry policy, attempts shown live   |
| Debugging means log-diving          | Event history in the Temporal UI    |
| Stuck booking: no cancel / refund   | `cancel` Update runs the saga       |
| Finding broken bookings             | Visibility query on `BookingStatus` |
| State lost when a process dies      | Any worker resumes from the history |

Failure injection presets (Happy path, Flaky payment, Supplier rejects,
No driver) trigger each scenario in one click.

## Prerequisites

- JDK 25. The Maven Wrapper (`./mvnw`) downloads Maven.
- Docker with Compose (or Podman with a Compose provider) for the
  Temporal dev server.
- `make`.

Run `./mvnw install` and `make infra-up` once while online. After that
everything runs offline: the UI assets come from WebJars, with no CDN and
no Node.js.

## Getting Started

```bash
make dev          # Temporal, worker and frontend in one terminal
```

Open <http://localhost:8080>, click **New booking**, pick a preset and
submit. The Temporal UI is on <http://localhost:8233>.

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

The dev server keeps its data in memory: removing or restarting its
container wipes every booking.

`make test` includes `BookingWorkflowReplayTest`, which replays recorded
histories (`booking-worker/src/test/resources/histories/`) against the
current workflow code, so a change that breaks running bookings
(non-determinism) fails before it ships. The comment at the top of that
class explains how to refresh a history; without a local `temporal` CLI,
prefix its command with `docker compose exec temporal`.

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
    FE -->|start, list, query, update, signal| T[Temporal Service]
    W[booking-worker<br/>workflow + activities] -->|polls taxi-booking| T
    W --> A[Fake supplier, payment,<br/>notification activities]
```

The frontend holds no business rule: it starts workflows, runs visibility
queries, reads one booking with the `view()` Query, sends the operator
actions as Updates and the driver's ETA as the `driverEta` Signal. The
transition table, the timer and the saga all live in the workflow.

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

| Module             | Description                                            |
| ------------------ | ------------------------------------------------------ |
| `booking-api`      | Contract: workflow interface, records, constants       |
| `booking-worker`   | Worker: `BookingWorkflow`, fake activities, tests      |
| `booking-frontend` | Web app (Thymeleaf, Alpine.js, plain CSS), client only |

## License

This project is licensed under the Apache-2.0 License — see
[LICENSE](LICENSE) for details.
