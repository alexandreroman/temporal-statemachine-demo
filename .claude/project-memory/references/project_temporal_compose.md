---
name: "Temporal dev server runs in Docker Compose"
description: "Local Temporal is the in-memory compose.yaml dev server; Casper worktrees remap its ports off CASPER_PORT"
type: project
---

# Temporal dev server runs in Docker Compose

The local Temporal server is the `temporal` service of `compose.yaml`
(`temporalio/temporal` image, `start-dev` with the `BookingStatus` search
attribute), started by `make infra-up`. Casper worktrees get their own port
band through `.casper.json` and `scripts/casper-setup.sh`, modelled on the
`temporal-batch-ops-demo` project.

The dev server keeps all its state in memory (`start-dev` with neither a
database file nor a volume): restarting or removing the container wipes
every booking. Bookings survive any number of worker stops; a server
restart is outside that guarantee.

**Why:** the user wants the workshop's Temporal server deployed with Docker
Compose, and several workspaces of the project running side by side. The
user wants the dev server in-memory only.

**How to apply:** add new local infrastructure as Compose services; derive
any new host port from `CASPER_PORT` in `scripts/casper-setup.sh` and read
it back from the generated files, never hard-code a second copy. The dev
server stays in-memory; docs say that a container restart wipes every
booking.
