---
name: "Demo runs in Docker Compose"
description: "Full demo under Compose by default (Temporal, 3 workers, UI); dev mode runs apps on the host; Casper Run/Dev; no CI image"
type: project
---

# Demo runs in Docker Compose

`make app-up` runs the whole demo under Compose: the in-memory Temporal
dev server (`temporal` service, `temporalio/temporal` image, `start-dev`
with the `BookingStatus` search attribute), the `worker` service with 3
replicas and the `frontend` service. Compose builds the app images from
the sources (root multi-stage `Dockerfile`, one target per app); no app
image is pushed to or pulled from a registry, and CI builds no image.

Dev mode (`make dev`, `make worker`, `make frontend`) runs the apps on
the host with only `temporal` in Compose. `make dev` stops the `worker`
and `frontend` containers first, keeping Temporal and its bookings: in
both modes the frontend binds the same host port and the workers poll the
same task queue.

In Casper, *Run* is `make app-up` (endpoints published to the info
panel first) and *Dev* is `make dev`, the same Make targets the docs
promote. Worktrees get their own port band through `.casper.json` and
`scripts/casper-setup.sh`, modelled on the `temporal-batch-ops-demo`
project.

The dev server keeps all its state in memory (`start-dev` with neither a
database file nor a volume): restarting or removing the container wipes
every booking. Bookings survive any number of worker stops; a server
restart is outside that guarantee.

**Why:** the user wants the whole demo started with one command, with
several workers to show that any worker resumes any booking, while
keeping a hot-reload dev mode; several workspaces of the project run
side by side. The user wants the dev server in-memory only, and the
docs to promote the Make targets over raw Compose commands.

**How to apply:** add new local infrastructure or app services to
`compose.yaml`; derive any new host port from `CASPER_PORT` in
`scripts/casper-setup.sh` and read it back from the generated files,
never hard-code a second copy. Docs lead with `make app-up` /
`make app-down` and present dev mode second; raw `docker compose`
commands appear only where no Make target exists (logs, listing,
stopping or scaling workers, running the Temporal CLI in the dev server
container). The dev server stays in-memory; docs say that a
container restart wipes every booking.
