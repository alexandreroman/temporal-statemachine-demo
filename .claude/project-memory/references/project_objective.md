---
name: "Project objective and audience"
description: "Temporal workshop illustrating the Taxi Ride booking use case for a Java/Spring Boot team"
type: project
---

# Project objective and audience

The project is a Temporal workshop that illustrates the Taxi Ride booking use
case. Its demo script runs live in under 10 minutes on a laptop (possibly
projected, offline once dependencies are downloaded), for a taxi-booking team
(Java / Spring Boot shop) evaluating Temporal to replace a hand-rolled state
machine embedded in a monolith. Their pains: unenforced state transitions,
bookings stuck in non-terminal states, manual retries through a
`booking_error` table, debugging by log-diving, and stuck bookings that the
customer cannot cancel or get refunded.

**Why:** every feature exists to show, live, how Temporal addresses one of
those pains.

**How to apply:** prefer demo clarity over production completeness; keep the
look neutral ("Taxi Booking demo") with no customer logo, brand name or brand
colours; out of scope unless asked: ride sharing (`RideWorkflow`), Worker
Versioning, authentication, persistence, Docker images, Kubernetes.
