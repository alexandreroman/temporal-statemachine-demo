---
name: "Temporal dev server runs in Docker Compose"
description: "Local Temporal is the compose.yaml dev server; Casper worktrees remap its ports off CASPER_PORT"
type: project
---

# Temporal dev server runs in Docker Compose

The local Temporal server is the `temporal` service of `compose.yaml`
(`temporalio/temporal` image, `start-dev` with the `BookingStatus` search
attribute), started by `make infra-up`. Casper worktrees get their own port
band through `.casper.json` and `scripts/casper-setup.sh`, modelled on the
`temporal-batch-ops-demo` project.

**Why:** the user wants the workshop's Temporal server deployed with Docker
Compose, and several workspaces of the project running side by side.

**How to apply:** add new local infrastructure as Compose services; derive
any new host port from `CASPER_PORT` in `scripts/casper-setup.sh` and read
it back from the generated files, never hard-code a second copy.
