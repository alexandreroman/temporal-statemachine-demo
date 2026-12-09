---
name: "Founding decisions"
description: "Name, license, stack and dependency policy chosen at project creation"
type: project
---

# Founding decisions

- Name: `booking-taxi-ride-workshop`. License: Apache-2.0.
- Maven groupId `io.temporal.workshops`, base package
  `io.temporal.workshops.booking.taxiride` (modules use `.api`, `.worker`,
  `.frontend` sub-packages).
- Stack: Java 25, Maven multi-module (`booking-api`, `booking-worker`,
  `booking-frontend`), Spring Boot 4 with `temporal-spring-boot-starter`.
  Approved extras: `spring-boot-devtools`, `webjars-locator-lite`.
- UI: the simplest implementation possible — Thymeleaf, Alpine.js and
  Pure.css via WebJars. No htmx. No database, no authentication, no
  Node/npm toolchain.
- The workflow design comes from the written brief alone: there is no
  `reference/BookingWorkflow.java` file.

**Why:** the audience is a Java / Spring Boot shop, so the demo uses their
stack; the demo must run offline, so frontend assets are served locally.

**How to apply:** ask the user before adding any dependency outside this
stack; keep all business rules in the workflow, never in the frontend.
