---
name: "Specs and plans stay out of Git"
description: "The .superlite/ folder, design specs and implementation plans are never committed"
type: feedback
---

# Specs and plans stay out of Git

The `.superlite/` folder, design specs and implementation plans are never
committed. They live under `.superlite/`, which `.gitignore` excludes.

**Why:** they are working material for building the project, not part of the
workshop deliverable.

**How to apply:** write specs and plans under `.superlite/`; never add them
to a commit, even through `git add -A`.
