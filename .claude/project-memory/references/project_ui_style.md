---
name: "UI style: travel-booking look, powered by Temporal"
description: "Navy band, white cards, blue actions, yellow accent; Durable State Machines title; Temporal is the only logo"
type: project
---

# UI style: travel-booking look, powered by Temporal

The frontend has a travel-booking look: a navy header band, white rounded
cards, bright blue filled buttons for actions, and a yellow accent. The
CSS custom properties at the top of `app.css` hold this palette.

The UI title is "Durable State Machines"; page titles read
`<page> · Durable State Machines`. The header holds the app's own taxi
icon and the title on the left, both linking to the list, and a
"powered by" label with the white Temporal logo on the right, linking to
temporal.io. Phones show only the left part of the header.

The Temporal logo is the only logo and Temporal the only brand name in the
UI: the travel-booking side stays brand-neutral, and committed files
describe that style in generic terms.

Navigation goes through each page's breadcrumb. Page actions such as
"New booking" sit in the page body. An action that needs input (driver
ID, cancellation reason) collects it in a modal dialog.

**Why:** a familiar booking-site look makes the taxi booking use case
concrete for the audience, and the Temporal credit names the technology
the demo shows.

**How to apply:** keep new UI elements within this palette and layout
vocabulary; the only logo or brand name allowed is Temporal's.
