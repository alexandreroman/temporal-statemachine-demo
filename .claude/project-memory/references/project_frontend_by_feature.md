---
name: "Frontend packaged by feature"
description: "booking-frontend is split by use case (create/list/detail/action/feedback), not by layer"
type: project
---

# Frontend packaged by feature

`booking-frontend` is packaged by feature under `frontend.booking`:
`create`, `list`, `detail`, `action` and `feedback` (the rating of a
completed booking, sent to its feedback child workflow). What several
features share sits directly in `frontend.booking` (or, for application
settings, in `frontend`). Each feature package owns its service, its page
and API controllers and its records. Types are package-private; `public`
is reserved for what several feature packages share and for
`Application`.

The Temporal error mapping of the JSON endpoints is one
`@RestControllerAdvice` scoped to `@RestController`, so every feature's API
answers the same `ProblemDetail` while the HTML pages keep Spring's default
error page.

**Why:** the frontend has a single business domain (booking), so a split by
layer would put everything in one package per layer; a split by use case
lets demo readers open one package and read one whole flow, from the
endpoint to the Temporal call. The shared advice avoids copying the same
exception handlers into every controller.

**How to apply:** put a new frontend endpoint, service method or record in
the package of the use case it serves (or a new feature package for a new
use case), and keep it package-private unless another feature needs it.
