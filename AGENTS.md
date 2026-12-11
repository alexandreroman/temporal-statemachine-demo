# Temporal State Machine Demo

Demo of a state machine run as a durable Temporal workflow, with taxi
booking as the use case: a Spring Boot worker runs the booking workflow
and the feedback child workflow each completed booking starts, a Spring
Boot web frontend starts, lists, queries, updates and signals bookings,
and queries and rates their feedback. The live demo steps are in
[DEMO.md](DEMO.md).

See [README.md](README.md) for full documentation.

## Tech stack

- Java, Maven multi-module build
- Spring Boot with `io.temporal:temporal-spring-boot-starter`
- Thymeleaf + Alpine.js (WebJar) + plain CSS (served locally — no Node/npm)
- JUnit 6 with Temporal's `TestWorkflowEnvironment`
- Docker Compose; one multi-stage `Dockerfile` (Java 25 JRE images)

## Build & run

The default way to run the demo is the full stack under Docker Compose,
with images built from the sources (root `Dockerfile`, one target per
app):

```bash
make app-up       # build, then run Temporal + 3 workers + UI on :8080
make app-down     # remove the stack (wipes every booking)
make test         # all tests, no Temporal server needed
```

Docs promote `make app-up` / `make app-down` over raw `docker compose`
commands; `docker compose` appears only where no target exists (logs,
listing, stopping or scaling workers, running the Temporal CLI in the dev
server container).

Dev mode runs the apps on the host, with only Temporal in Compose:

```bash
make infra-up     # Temporal dev server (Docker Compose)
make worker       # booking worker
make frontend     # UI on http://localhost:8080
make dev          # Temporal + worker + frontend together
make infra-down   # remove the whole stack (wipes every booking)
```

`make dev` stops the containerized `worker` and `frontend` first: they
would bind the same host port and poll the same task queue.

In a Casper worktree, `scripts/casper-setup.sh` writes
`compose.override.yaml` and `config/application-default.yaml` to remap
the host ports off `CASPER_PORT` (see `.casper.json`). Casper's *Run* button
runs `make app-up`, *Dev* runs `make dev`. CI builds no image.

## Modules

- `booking-api` — shared contract (booking and feedback workflow
  interfaces, records, constants); plain jar, no Spring.
- `booking-worker` — Spring Boot app running the Temporal Worker: the
  booking workflow and its feedback child workflow, fake activities with
  failure injection, tests.
- `booking-frontend` — Spring Boot web app, Temporal client only:
  starts, lists, queries, updates and signals bookings; queries and
  updates (rates) the feedback child.

## Agents

Use the following agents (from the
[skillbox](https://github.com/alexandreroman/skillbox)
plugin) for all code tasks:

- **code-writer** — for ANY task that writes,
  modifies, or refactors code. This includes
  one-line fixes, import changes, visibility
  tweaks, and adding assertions. Never edit
  source files directly — always delegate to
  this agent.
- **code-reviewer** — for read-only code review
  before merging or when investigating issues.

## Memory

The project memory index is imported below, so
project context from previous conversations is
loaded at the start of every conversation:

@.claude/project-memory/MEMORY.md

Use the **project-memory** skill (from the
[skillbox](https://github.com/alexandreroman/skillbox)
plugin) proactively — without being asked — whenever
the conversation reveals project decisions, deadlines,
team context, external references, workflow preferences,
or corrective feedback worth persisting across
conversations.

**Important:** Always use the **project-memory**
skill to persist information. Never use the built-in
auto-memory system (`~/.claude/projects/.../memory/`)
for project decisions or context — it is local and
not shared with the team.

## Conventions

- Line length limits for readability:
  - Text / Markdown: 80 columns max
  - Code: 120 columns max
- Follow standard Markdown conventions: blank line
  before and after headings, blank line before and
  after lists, fenced code blocks with a language tag
- Business rules live in the workflows (`BookingWorkflowImpl` and its
  transition table, `FeedbackWorkflowImpl`); the frontend never decides
  what is allowed.
- Workflow code stays deterministic: time from
  `Workflow.currentTimeMillis()`, waiting with `Workflow.await`,
  I/O only in activities.
- Every record serialized to JSON (Temporal and REST payloads)
  carries `@JsonInclude(NON_DEFAULT)` and
  `@JsonIgnoreProperties(ignoreUnknown = true)`; readers (Java
  and the pages' JavaScript) treat a missing field as its default.
- Comments explain the *why* for readers discovering Temporal.
- Design specs and plans live in `.superlite/`, never committed.
