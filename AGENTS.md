# booking-taxi-ride-workshop

Taxi Booking demo showing how Temporal replaces a hand-rolled booking
state machine: a Spring Boot worker runs the booking workflow, a Spring
Boot web frontend starts, lists, queries and updates bookings.

See [README.md](README.md) for full documentation.

## Tech stack

- Java, Maven multi-module build
- Spring Boot with `io.temporal:temporal-spring-boot-starter`
- Thymeleaf + Alpine.js + Pure.css (WebJars, served locally — no Node/npm)
- JUnit 5 with Temporal's `TestWorkflowEnvironment`

## Build & run

```bash
make test         # all tests, no Temporal server needed
make dev-server   # Temporal dev server with the BookingStatus attribute
make worker       # booking worker
make frontend     # UI on http://localhost:8080
make dev          # dev server + worker + frontend together
```

## Modules

- `booking-api` — shared contract (workflow interface, records,
  constants); plain jar, no Spring.
- `booking-worker` — Spring Boot app running the Temporal Worker:
  workflow, fake activities with failure injection, tests.
- `booking-frontend` — Spring Boot web app, Temporal client only:
  starts, lists, queries and updates bookings.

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
- Every business rule lives in `BookingWorkflowImpl` and its
  transition table; the frontend never decides what is allowed.
- Workflow code stays deterministic: time from
  `Workflow.currentTimeMillis()`, waiting with `Workflow.await`,
  I/O only in activities.
- Comments explain the *why* for readers discovering Temporal.
- Design specs and plans live in `.superlite/`, never committed.
