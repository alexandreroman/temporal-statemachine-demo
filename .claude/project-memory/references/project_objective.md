---
name: "Project objective and audience"
description: "Temporal state machine demo, taxi booking use case, for developers discovering Temporal"
type: project
---

# Project objective and audience

The project demonstrates how Temporal replaces a hand-rolled state machine,
with taxi booking as its use case. Its audience is developers discovering
Temporal, typically Java / Spring Boot developers who maintain a state
machine embedded in an application. Its demo script runs live in under 10
minutes on a laptop (possibly projected, offline once dependencies are
downloaded).

It addresses the classic pains of a hand-rolled state machine: state
transitions that nothing enforces, bookings stuck in non-terminal states,
manual retries through an error table (`booking_error`), debugging by
log-diving, and stuck bookings that the customer cannot cancel or get
refunded.

**Why:** every feature exists to show, live, how Temporal addresses one of
those pains.

**How to apply:** prefer demo clarity over production completeness; follow
the UI style note for titles, branding and look; out of scope unless asked:
ride sharing (`RideWorkflow`), Worker Versioning, authentication,
persistence, Docker images, Kubernetes.
