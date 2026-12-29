# Navigation map

Top-level tabs: **Home · Connections · Databases · Settings** (bottom bar on phones, navigation rail or drawer
on larger widths; all four are shown on phones). Home is the start destination.

Two kinds of moves, and nothing else:

- **Tab switch** (`NavController.openTab`, `app/.../navigation/TabNavigation.kt`): back to Home first, saving the
  state of the tab being left (`popUpTo(Home) { saveState = true }`), then the target tab with its saved state
  (`launchSingleTop`, `restoreState`): scroll position, search, filter chips and expanded folders come back. The back
  stack is always `[Home]` or `[Home, Tab]`, so a tab is never stacked twice. Back from a tab goes to Home and Back
  from Home leaves the app. A filter or the kind picker is handed to the reused Connections tab as a one-shot
  `ConnectionsRequest` through its back stack entry, never as a new route instance.
- **Push**: one full-screen destination on top of the current screen. Back pops it.

Motion (`NexTransitions`, `core/ui/.../motion/NexTransitions.kt`): tab switches **fade through** (fade + 92 % scale,
200 ms); pushes use **shared axis X** (in from the end, 300 ms; Back is the mirror); tasks on top (*modal*: a new
connection, PIN setup) use **shared axis Y** and close with ✕. The predictive back gesture (Android 14+) scrubs
the same pop animation over the real previous screen. With *Reduce motion* every transition is a 90 ms
crossfade. On phones the bottom bar slides out with a fade while a push or a modal comes in and slides back on
Back; on tablets the rail stays for second-level screens that are not immersive (search, settings sub-screens,
editing a connection) and hides for sessions (SSH, RDP, web), onboarding and modals.

While the app is locked, launcher shortcuts and notification taps wait behind the lock screen and are routed
after unlock.

## Entry points

| Entry point | Destination | Kind | Back |
|---|---|---|---|
| Bottom bar / rail → Home, Connections, Databases, Settings | that tab | tab switch | Home (from Home: leaves the app) |
| Home top bar → Search | Search | push | Home |
| Home top bar → Settings | Settings tab | tab switch | Home |
| Home quick action *SSH* | SSH hub (saved SSH connections, quick connect) | push | Home |
| Home quick action *Remote desktop* | Connections tab, RDP filter | tab switch | Home |
| Home quick action *SQL* | Databases tab | tab switch | Home |
| Home quick action *Web pages* | Connections tab, Web filter | tab switch | Home |
| Home quick action *Devices* | Devices (imported devices by room, Home Assistant hubs) | push | Home |
| Home hero *N active sessions* (while a session is live) | SSH sessions (or the RDP / web / database screen of that session) | push | Home; the session keeps running |
| *N active sessions* bar above the navigation on Connections, Databases, Settings | as above | push | the tab it was opened from |
| Home quick action *Add connection* | Connections tab with the kind picker open | tab switch | closes the picker, then Home |
| Home empty state *Add connection* | same as the quick action | tab switch | closes the picker, then Home |
| Home favourite or recent connection | by kind: SSH session, web page, RDP session, database workspace, Home Assistant hub (push); MQTT broker: connection detail dialog | push / dialog | previous screen |
| Home favourite device | its Home Assistant hub with the device's details sheet open (devices without a hub: Devices) | push | Home |
| Home favourite routine | — (information only; routines have no screen yet) | — | — |
| Search result: connection | by kind, as above, on top of Search | push / dialog | Search |
| Search result: device | as a Home favourite device | push | Search |
| Search result: routine | Home | tab switch | leaves the app |
| Search result: snippet | Connections tab | tab switch | Home |
| Launcher shortcut `ssh` | SSH hub, on top of the current screen | push | previous screen |
| Launcher shortcut `rdp` | Connections tab, RDP filter | tab switch | Home |
| Launcher shortcut `sql` | Databases tab | tab switch | Home |
| Launcher shortcut `devices` | Devices, on top of the current screen | push | previous screen |
| Launcher shortcut `add` | Connections tab with the kind picker open | tab switch | closes the picker, then Home |
| Notification tap (any channel, session keep-alive) | the app at its current screen (no navigation) | — | as on that screen |
| Deep links | none are declared | — | — |
| Connections / Databases row | by kind, as above | push / dialog | the tab |
| Connections row ⋮ → Edit; connection detail → Edit | connection editor (phones; a pane on expanded widths) | push (←) | previous screen |
| Devices → device row | its hub with the device's details open | push | Devices |
| Devices → *Add Home Assistant hub* (empty state) | new-connection editor (IoT hub, Home Assistant) | modal (✕) | Devices |
| Home Assistant hub → ⋮ *Open Home Assistant dashboard* | web view of the hub's address (same pinned certificate) | push | hub |
| Home Assistant hub → ⋮ *Edit hub*, error card *Edit hub* | connection editor | push (←) | hub |
| Home Assistant hub → entity tile (long-press, or tap on entities without a tap action) | entity details sheet | sheet | closes the sheet |
| *N active sessions* with a Home Assistant hub connected | the hub | push | previous screen |
| Expanded widths: row ⋮ → Edit, FAB, empty-pane *New connection* | editor in the right pane (the row stays highlighted) | pane | ✕ closes the pane; Back leaves the tab |
| SSH session tab, long-press | session actions menu (rename, duplicate / save, disconnect, close, close all) | menu | dismisses the menu |
| SSH overflow → *Full screen* | the terminal without app bar and tabs | in place | Back or the floating button leaves full screen |
| Connections FAB, kind picker, empty-state *Add* | new-connection editor | modal (✕) | previous screen |
| Connection editor → Save / Delete / ✕ or ← | pops | — | previous screen; with unsaved changes Back asks to discard first |
| Connection editor / SSH / RDP / web → Home icon | Home tab | tab switch | leaves the app |
| SSH hub → *Add SSH connection* | new-connection editor (SSH) | modal (✕) | SSH hub |
| RDP session → ⋮ *Edit connection* | connection editor | push (←) | RDP session (the session keeps running) |
| Settings → App lock on / *Change PIN* | PIN setup, then "Unlock with biometrics?" when the device can do it (*Change PIN* first asks "Confirm it's you" while *Require unlock for sensitive actions* is on) | modal (✕) | Settings |
| Settings → credentials, known hosts, backup, diagnostics, licences | that screen | push (←) | Settings |
| Onboarding → *Set up app lock* | PIN setup (+ biometrics offer) | modal (✕) | onboarding |
| Onboarding → first connection | new-connection editor | modal (✕) | onboarding |
| Onboarding → *Skip* (top bar, every page but the last) | Home (onboarding removed from the back stack) | tab switch | leaves the app |
| Onboarding → *Start using NexControl* | Home (onboarding removed from the back stack) | tab switch | leaves the app |

Settings is a tab on every layout, so its top bar has no Back arrow.

Covered by `app/src/test/kotlin/NavigationTest.kt` (quick actions, shortcuts, duplicates, Back, selected tab,
motion kinds, scroll position, returning to a live session). Verified on the emulator on 2026-10-17
(`docs/e2e/2026-10-17-ui-overhaul.md`).
