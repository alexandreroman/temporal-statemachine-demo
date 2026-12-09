---
name: "Founding decisions"
description: "Name and its client-first meaning, license, stack and dependency policy"
type: project
---

# Founding decisions

- Name: `booking-taxi-ride-workshop`. License: Apache-2.0.
- The name reads `<client>-<use case>-workshop`: the `booking` segment
  designates the client, not the booking domain noun, and `taxi-ride` is
  the use case. Committed files never name the client.
- Maven groupId `io.temporal.workshops`, base package
  `io.temporal.workshops.booking.taxiride` (modules use `.api`, `.worker`,
  `.frontend` sub-packages), following the same
  `workshops.<client>.<use case>` hierarchy.
- Stack: Java 25, Maven multi-module (`booking-api`, `booking-worker`,
  `booking-frontend`), Spring Boot 4 with `temporal-spring-boot-starter`.
  Approved extras: `spring-boot-devtools`, `webjars-locator-lite`.
- UI: the simplest implementation possible — Thymeleaf, Alpine.js via
  WebJars, and one hand-written stylesheet (plain CSS, no CSS framework).
  No htmx. No database, no authentication, no
  Node/npm toolchain.
- The workflow design comes from the written brief alone: there is no
  `reference/BookingWorkflow.java` file.

**Why:** the audience is a Java / Spring Boot shop, so the demo uses their
stack; the demo must run offline, so frontend assets are served locally.

The client-first word order of the name is deliberate, and keeping the
client unnamed lets the repository stay brand-neutral.

**How to apply:** ask the user before adding any dependency outside this
stack; keep all business rules in the workflow, never in the frontend;
keep the project name and package as they are, word order included, and
refer to the client only as "the client" in committed files.
