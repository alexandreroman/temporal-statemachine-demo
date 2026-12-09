---
name: "UI style follows the client's own site"
description: "Frontend look borrows the client's website layout and palette, never its logo or name"
type: project
---

# UI style follows the client's own site

The frontend's look is modelled on the client's public website: a navy
header band, white rounded cards, bright blue filled buttons for actions,
and a yellow accent. Its colours follow the client's palette. The UI shows
no client logo and no client name. Committed files describe the style in
generic terms and never name the client or its website.

The header holds the app's own taxi icon and the "Taxi Booking demo" title,
both linking to the list. Navigation goes through each page's breadcrumb.
Page actions such as "New booking" sit in the page body. An action that
needs input (driver ID, cancellation reason) collects it in a modal dialog.

**Why:** the audience is the client's own team, and a familiar look makes
the demo feel like their product while the repository stays unnamed.

**How to apply:** keep new UI elements within this palette and layout
vocabulary (the CSS custom properties in `app.css` hold it); never add a
client logo, a brand name, or wording that names the client.
