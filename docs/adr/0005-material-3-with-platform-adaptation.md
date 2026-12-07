# 0005. Material 3 components with platform adaptation

Status: accepted

## Context

The first interface drew every control by hand from Compose foundation primitives. It worked, but it
looked like a web page in a window: flat text columns, pill tabs, a second menu bar under the title
bar, no icons, and the same layout on a phone and on a desktop. A hand drawn text field, switch and
chip also miss behaviour that users expect, such as ripples, hover states, touch target sizes and
accessibility roles.

## Decision

`ui` uses Compose Material 3 for components and theming, and adapts the result per platform.

- **Components.** Buttons, switches, check boxes, chips, drop down menus, segmented buttons and
  navigation come from Material 3. `components/Components.kt` wraps them with the names the screens
  already use, so screens do not depend on Material directly where a wrapper exists.
- **Colors.** `Brand` holds Revenant's own light and dark schemes. On Android 12 and later the
  system's dynamic colors are used by default, and Settings has "Use system colors" to switch back.
  `Palette` reads every color from the active Material scheme, so both work with the same screens.
- **Layout.** The window width chooses the navigation: a top bar with a bottom navigation bar below
  600 dp, a navigation rail from 600 dp, and a sidebar from 840 dp. Lists and details sit side by
  side when the content is wide enough and replace each other when it is not, with the system back
  gesture going back to the list.
- **Windows 11 on desktop.** `Metrics.desktop` selects compact controls (32 dp), small corners (4 dp
  controls, 8 dp cards), a drop down for settings with several choices, a scroll bar, the arrow
  cursor and a flat window color with lighter cards. There is no in-window menu bar. Its actions are
  in the app and the tray menu.
- **Icons.** `material-icons-core` 1.7.3, the last release. The app uses five icons from it.

## Consequences

`ui` depends on Material 3, which is Compose, so rule 1 and the platform API rule still hold. Compose
Multiplatform and Material 3 move on one version line from 1.13. On desktop the look is Windows 11
flavoured Material, not the native controls. A stricter Fluent look would need a Fluent component
library or custom controls; none is mature enough to depend on today. Scroll bars are drawn by
`PlatformScrollbar`, which exists only on desktop.
