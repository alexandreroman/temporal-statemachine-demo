# Project Memory

> **Note wording** — state permanent facts in the
> present tense. A note read out of context must
> not reveal what it replaces or what just
> happened. Ban narration markers: "now", "no
> longer", "previously / used to", "reverses /
> replaces", "kept", "changed to", "reintroduce",
> "the user asked to". Phrase prohibitions
> positively ("the API is versioned under /v2"),
> not as the negation of a former state. Test:
> remove the note from its context — if a sentence
> only makes sense knowing the prior state,
> rewrite it.

- [Project objective and audience](references/project_objective.md) — Temporal state machine demo, taxi booking use case
- [Founding decisions](references/project_founding_decisions.md) — name, groupId, package, license, stack, UI
- [Specs and plans stay out of Git](references/feedback_untracked_specs.md) — .superlite/, specs and plans are never committed
- [Demo runs in Docker Compose](references/project_temporal_compose.md) — Temporal + 3 workers + UI under Compose; make dev on host; Casper Run/Dev
- [Frontend packaged by feature](references/project_frontend_by_feature.md) — create/list/detail/action/feedback packages, not layers
- [UI style: travel-booking look, powered by Temporal](references/project_ui_style.md) — palette, Durable State Machines title, Temporal logo only
