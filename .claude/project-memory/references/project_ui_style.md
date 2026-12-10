---
name: "UI style: travel-booking look, brand-neutral"
description: "Navy band, white cards, blue actions, yellow accent; State Machine demo title; no logo or brand name"
type: project
---

# UI style: travel-booking look, brand-neutral

The frontend has a travel-booking look: a navy header band, white rounded
cards, bright blue filled buttons for actions, and a yellow accent. The
CSS custom properties at the top of `app.css` hold this palette. The UI
shows no company logo and no brand name, and committed files describe the
style in generic terms.

The header holds the app's own taxi icon and the "State Machine demo"
title, both linking to the list; page titles read `<page> · State Machine
demo`. Navigation goes through each page's breadcrumb. Page actions such
as "New booking" sit in the page body. An action that needs input (driver
ID, cancellation reason) collects it in a modal dialog.

**Why:** a familiar booking-site look makes the taxi booking use case
concrete for the audience, while the repository stays brand-neutral.

**How to apply:** keep new UI elements within this palette and layout
vocabulary; never add a company logo, a brand name, or wording that names
a company.
