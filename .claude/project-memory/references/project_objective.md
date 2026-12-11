---
name: "Project objective and audience"
description: "Temporal state machine demo, taxi booking use case, for developers discovering Temporal"
type: project
---

# Project objective and audience

The project demonstrates a state machine run as a durable Temporal
workflow, with taxi booking as its use case. Its audience is developers
discovering Temporal, typically Java / Spring Boot developers who build
long-running business processes. Its demo script runs live in under 10
minutes on a laptop (possibly projected, offline once dependencies are
downloaded).

Each demo step shows one Temporal feature at work in the booking
workflow. Docs, comments and UI present each Temporal feature on its own
terms, by what it does for the booking.

**Why:** the demo stays generic and shows, live, what each Temporal
feature brings to a booking workflow.

**How to apply:** prefer demo clarity over production completeness;
describe each feature by what it does; follow the UI style
note for titles, branding and look; out of scope unless asked:
ride sharing (`RideWorkflow`), Worker Versioning, authentication,
persistence, Kubernetes.
