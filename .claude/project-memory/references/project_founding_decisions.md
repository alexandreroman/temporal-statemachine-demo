---
name: "Founding decisions"
description: "Name, groupId, package, license, stack, UI and dependency policy"
type: project
---

# Founding decisions

- Name: `temporal-state-machine-demo`. License: Apache-2.0.
- The name describes what the project demonstrates: a state machine built
  with Temporal. Taxi booking is its use case, so "booking" in module and
  class names (`booking-api`, `BookingWorkflow`, ...) is the domain noun.
- Maven groupId `io.temporal.demos`, base package
  `io.temporal.demos.statemachine` (modules use `.api`, `.worker`,
  `.frontend` sub-packages).
- Stack: Java 25, Maven multi-module (`booking-api`, `booking-worker`,
  `booking-frontend`), Spring Boot 4 with `temporal-spring-boot-starter`.
  Approved extras: `spring-boot-devtools`, `webjars-locator-lite`.
- UI: the simplest implementation possible — Thymeleaf, Alpine.js via
  WebJars, and one hand-written stylesheet (plain CSS, no CSS framework).
  No htmx. No database, no authentication, no
  Node/npm toolchain.
- The workflow design comes from the written brief alone: there is no
  `reference/BookingWorkflow.java` file.
- Committed files name no company or brand: the repository stays
  brand-neutral.

**Why:** Java / Spring Boot is the most common stack among the developers
the demo addresses; the demo must run offline, so frontend assets are
served locally.

**How to apply:** ask the user before adding any dependency outside this
stack; keep all business rules in the workflow, never in the frontend;
put new code under `io.temporal.demos.statemachine`.
