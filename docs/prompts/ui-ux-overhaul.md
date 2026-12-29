# Prompt: NexControl UI/UX overhaul

Paste everything below the line into a coding agent session opened on this repository.

---

You are a senior Android product designer and Jetpack Compose engineer. Your job is to make
NexControl (an SSH / RDP / database / IoT remote-control app, Compose + Material 3, multi-module
Gradle) **look polished and premium** and to make **navigation and forms feel effortless**. Work
directly in the code, keep the existing architecture (Hilt, ViewModels, `core:ui` design system,
type-safe Navigation Compose routes) and ship the work as small, reviewable commits.

## Ground rules

- **Design system first.** Every visual change goes through `core/ui` (theme, `Spacing`, shared
  components in `core/ui/.../components`). Screens should not hand-roll paddings, colors or shapes.
  If a screen needs a new pattern, add it to `core/ui` and reuse it.
- **Keep what's good:** accessibility semantics (`heading()`, `Role`, `contentDescription`,
  48dp touch targets), status shown with icon + text (never color alone), `LocalReducedMotion`,
  AMOLED mode, dynamic color, the JetBrains Mono `CodeTextStyle` for technical text, secret-field
  behaviour (no autocorrect, explicit reveal).
- **All user-facing text in `strings.xml`.** No hard-coded strings (e.g. the `"✓"` in
  `ConnectionsScreen.kt` `MoveToFolderDialog`).
- **Respect reduced motion**: every new animation must be skipped when `LocalReducedMotion` is true.
- **Do not change** persistence models, protocol modules or security behaviour unless a UI change
  strictly requires it; if it does, say so in the commit message.
- **Verify** after each step: `./gradlew assembleDebug testDebugUnitTest lintDebug`. Update the
  existing Robolectric screen tests (`feature/connections/src/test/kotlin/ConnectionEditorScreenTest.kt`,
  `feature/home/src/test/kotlin/HomeScreenTest.kt`) when you change what they assert, and add tests
  for new form behaviour. Never delete or skip a test to get green.

## 1. Forms: shorter, smarter, fewer dropdowns

The connection editor (`feature/connections/.../editor/ConnectionEditorScreen.kt`,
`EditorSections.kt`) uses `OptionSelector` (a read-only text field + dropdown) for nearly
everything. Dropdowns hide options, cost two taps, and make the form long. Rule of thumb:

| Choice shape | Use |
|---|---|
| On/off | `Checkbox` row or `SwitchRow` |
| 2–4 short options | `SingleChoiceSegmentedButtonRow` or `FilterChip` row |
| Small numeric range | Slider with value label, or chips for presets |
| Many / dynamic options (folders, saved credentials, engines) | Keep a dropdown or bottom-sheet picker |

Concrete fixes:

1. **"Ask every time" → checkbox.** In `PasswordCredential` the "Ask every time / Enter a new
   password / Saved: X" dropdown should become:
   - a password field shown by default,
   - a **"Ask for password every time I connect"** checkbox under it; when checked, hide the field,
   - a small **"Use saved password"** text button / chip that opens a picker of saved credentials
     only when any exist; when one is chosen, show it as a removable chip in place of the field.
   Do the same for the token variant (Home Assistant) — its "No password" option becomes a
   checkbox too. Keep the `CredentialChoice` model; this is a presentation change.
2. **SSH auth type** (`AuthenticationSection`): 3 options → segmented button
   (Password · Key · Interactive), not a dropdown.
3. **Private key** (`KeyCredential`): replace the "Paste or import / Saved / Generate" dropdown
   with three clear actions — *Paste*, *Import file*, *Generate Ed25519* — plus "Use saved key"
   when saved keys exist. The pasted-key and passphrase fields only appear in *Paste* mode.
   Passphrase should be collapsed behind "Key has a passphrase" checkbox.
4. **Environment** (`OrganisationSection`): chips with the environment colours from
   `NexTheme.status` (None · Dev · Test · Staging · Prod), production clearly emphasised.
5. **Favorite**: move to a star toggle in the editor's top app bar instead of a row at the bottom.
6. **Tags**: chip input (type + Enter/comma creates a chip, chips removable) instead of a
   comma-separated text field.
7. **Advanced sections**: segmented buttons / chips for RDP color depth, security, input mode,
   audio, SSL mode; a slider for terminal font size; chips for keep-alive, timeouts, scrollback.
   Terminal type and color scheme stay as pickers, but the color scheme picker should show a
   **live preview swatch** of each scheme.
8. **Description** belongs under a collapsed "Notes" affordance, not always visible.
9. **Progressive disclosure:** the default new-SSH form should fit on one phone screen:
   *Name (optional — default to host), Host, Port, Username, Password (+ ask-every-time checkbox)*.
   Everything else lives in collapsible sections (Organisation, Advanced) with a one-line summary
   of current values when collapsed (e.g. "Folder: Servers · Prod · 2 tags").
   Replace the bare "Advanced settings" `TextButton` toggle with a proper expandable section header
   (shared component in `core:ui`, animated chevron, `stateDescription` for TalkBack).
10. **Smart defaults & paste:** pasting `user@host:port` into Host should split it into the three
    fields. Name auto-fills from host until the user edits it.
11. **Keyboard flow:** every field has the correct `ImeAction`; the last field uses `Done` →
    save. Focus moves to the first invalid field on failed save and scrolls it into view.
12. **Primary action placement:** keep Save in the top bar, but also add a sticky bottom bar on
    phones with **Test connection** (secondary) and **Save** (primary) so the user never scrolls to
    find them. Show test result inline in that bar (latency chip / error snackbar with details).
13. **Delete** moves into the top-bar overflow menu, not the end of the form.

Apply the same audit to every other form: Settings (`SettingsScreen.kt` — theme mode is 4 options
→ segmented/visual theme cards; lock timeout → chips), credentials, backup, PIN setup, folder
dialogs, SSH Quick connect.

## 2. Navigation: no dead ends, no surprises

Problems found in `app/.../navigation/NexNavigation.kt`, `TopLevel.kt`, `ShortcutRouter.kt`:

1. **Tapping an RDP / Database / IoT connection opens its editor** (`ConnectionRouter.open`).
   Users expect tap = connect. Until those protocols have session screens, tap should open a
   **connection detail sheet** (status, endpoint, last connected, *Connect* (disabled + "coming
   soon" if unsupported), *Edit*, *Duplicate*), not drop the user into a form.
2. **Dead-end quick actions:** `QuickAction.AUTOMATION` routes to Home (where the user already is);
   `onOpenDevice` / `onOpenSnippet` jump to the generic Connections tab; `onOpenRoutine` goes Home.
   Either route to a real destination or hide the entry point. Nothing should "do nothing".
3. **"Add connection" always assumes SSH** (Home quick action, empty state, launcher shortcut
   `"add"`). Open the existing `KindPickerSheet` first (move it to a shared place), with SSH
   pre-highlighted.
4. **Duplicate back stack entries:** `QuickAction.RDP` / `DEVICES` and shortcuts call
   `navController.navigate(ConnectionsDestination(...))` instead of `navigateTopLevel`, stacking a
   second Connections screen. Make filtered tab navigation go through one helper that reuses the
   tab and sets the filter.
5. **Settings is hidden on phones** (`compactVisible = false`) and only reachable via a Home top-bar
   icon. Either make it a 4th bottom-nav item or add a consistent profile/settings entry to every
   top-level screen's top bar. Settings also always shows a back arrow even when it is a top-level
   destination on rail/drawer layouts — hide it there.
6. **Bottom bar disappears on every non-top-level screen.** That's fine for the terminal and
   editor, but transitions must be smooth: animate the nav suite in/out and use shared-axis /
   fade-through transitions between tabs and slide transitions for push navigation (respect
   reduced motion).
7. **Active sessions are hard to get back to.** When any SSH session is alive, show a persistent
   "N active sessions" pill/mini-bar above the bottom navigation (and a card at the top of Home)
   that returns to the terminal. Back from the terminal should not feel like it killed the session.
8. **Tablet list-detail** (`ConnectionsRoute` EXPANDED): `onEdit` hard-codes
   `ConnectionKind.SSH` in `EditorArgs` — pass the real kind. The detail pane shows a back arrow
   (`showBack = true`) and an empty state that just repeats the "Connections" title with no
   action; use `ListDetailPaneScaffold` (material3-adaptive), highlight the selected row, and give
   the empty pane a helpful prompt + "New connection" action.
9. **Predictive back** (Android 14+): enable `android:enableOnBackInvokedCallback` and make sure
   `BackHandler`s (editor discard dialog) cooperate with it.
10. **Search** (`SearchScreen.kt`) should be reachable from every top-level tab (top bar icon) and
    results should route exactly like a tap in the list.
11. Deep links / shortcuts: verify every `ShortcutRouter` target lands on a screen with a working
    back path to Home.

Produce a short navigation map (markdown table: entry point → destination → back goes to) in
`docs/navigation.md` and make sure every row is correct after your changes.

## 3. Theme and visual polish — "impressive, but a tool"

Current theme (`core/ui/.../theme`): graphite surfaces, signal-blue primary, teal secondary,
restrained radii, stock Material type scale with SemiBold titles. It's clean but flat and generic.
Elevate it without turning it into a toy:

1. **Brand identity:** refine the palette into a full tonal set (generate with Material Theme
   Builder logic) and give the app one signature accent — e.g. a subtle blue→teal gradient used
   *only* on the Home hero, primary FAB and onboarding. Keep saturated color reserved for state.
2. **Typography:** introduce a display/heading face (e.g. Inter or Space Grotesk, bundled under
   OFL with a license file next to `licenses/JetBrainsMono-OFL.txt`) and keep JetBrains Mono for
   technical text. Tighten letter-spacing on headlines, define `Type.kt` roles explicitly.
3. **Surfaces & depth:** use tonal elevation consistently (`surfaceContainerLow` for cards,
   `High` for sheets), 1dp `outlineVariant` hairlines instead of heavy dividers, consistent
   `shapes.large` cards. Remove ad-hoc `Card` color overrides from screens.
4. **Home dashboard** (`HomeScreen.kt`):
   - A hero header with greeting, network status (Wi-Fi / VPN / offline) as a chip, and the active
     sessions card.
   - Quick actions as a 3-column grid of equal tiles with tinted icon containers, not a ragged
     `FlowRow` of varying widths.
   - Stat tiles that show "0" for everything look empty — hide zero stats or show them as a
     compact single "Nothing running" line; non-zero stats get emphasis.
   - Favorites as horizontal cards (kind icon, name, endpoint, env badge, one-tap connect).
   - Recent list grouped by day with relative time.
5. **Connection rows** (`ItemRow`, `ConnectionRowItem`): per-kind icon tile colors (SSH, RDP, DB,
   IoT each get a distinct tonal container), live status dot on the tile, tags as tiny chips,
   swipe actions (favorite / delete with undo snackbar) in addition to the overflow menu, and
   folder rows with a proper indentation guide.
6. **Empty / loading / error states:** skeleton shimmer placeholders instead of a centered spinner
   (`LoadingState`), illustrated empty states, and fix the "no results" state that currently
   passes `message = ""` — say what was searched and offer "Clear filters".
7. **Terminal screen** (`SshScreen.kt`): the top bar is crowded (title + state + latency +
   3 actions + a 12-item overflow). Move session-level actions (rename, duplicate/save, disconnect,
   close, close all) to a long-press menu on the session tab; keep search, snippets, paste in the
   bar; font size via pinch (already supported) plus a small A−/A+ control instead of two menu items
   that don't close the menu. Status overlay ("Connecting…", "Session ended") should be a
   centered, translucent card with clear primary action. Latency as a colored chip (green/amber/red).
   Offer an immersive/full-screen toggle that hides the app bar.
8. **Onboarding** (`OnboardingScreen.kt`): add a progress indicator (dots/stepper) instead of
   "Step x of y" text, horizontal pager with swipe, illustrations, and a persistent Skip. The
   first-connection step lists kinds as large selectable cards.
9. **Motion:** subtle, purposeful — `animateContentSize` on expanding sections, crossfade
   between loading/content, list item placement animations, press-scale on tiles. All gated on
   `LocalReducedMotion`.
10. **Bottom sheets & dialogs:** consistent drag handle, title style, and `navigationBarsPadding`;
    prefer bottom sheets over `AlertDialog` for pickers on phones (Move to folder, New session).
11. **Edge-to-edge:** confirm every screen handles insets correctly (status bar, nav bar, IME,
    display cutouts), especially the terminal's extra-keys bar with the keyboard open.
12. **Dark/AMOLED/light parity:** check every new component in all three modes and with dynamic
    color on and off.

## 4. Micro-interactions and feedback

- Snackbars with **Undo** for delete connection / delete folder / clear history instead of (or
  after) confirmation dialogs where the action is reversible.
- Haptic feedback on long-press menus, favorite toggle, and successful connection test.
- Copy actions (public key, fingerprint, endpoint) show a brief confirmation and a check icon.
- Disabled controls explain why (e.g. biometric unavailable, "Connect" for unsupported protocols).
- Inline validation as the user leaves a field, not only on save.

## 5. Process

1. Start by auditing: list every screen and every `OptionSelector` / `AlertDialog` / `TextButton`
   toggle in the repo, and classify each with the table in section 1. Put this audit at the top of
   your first commit message or in `docs/ui-audit.md`.
2. Build the design-system pieces first (theme tokens, expandable section, segmented/choice-chip
   field, chip input, skeleton loader, kind colors, detail sheet), each with `@Preview`s for light,
   dark and AMOLED, then migrate screens one at a time.
3. Order of migration: connection editor → navigation fixes → Home → Connections list →
   SSH terminal chrome → Settings & sub-screens → onboarding.
4. After each screen: build, run unit tests and lint, and capture before/after screenshots
   (Robolectric/Paparazzi or emulator) into `docs/screenshots/` so reviewers can see the change.
5. **Run end-to-end verification after the UI changes.** Use the existing E2E guide in
   `docs/E2E_TEST_PROMPT.md` as a starting point, but update or extend its scenarios to cover the
   screens and flows changed in this work. Run the automated checks available in the repository,
   then exercise the app on an emulator or device. Cover at least:
   - Fresh launch and onboarding, including Skip, completion, relaunch, and rotation where relevant.
   - Creating, editing, favoriting, duplicating, moving, and deleting a connection; validation,
     persistence after relaunch, and undo or confirmation behavior.
   - Home, connection lists, search, filters, empty states, settings, and every primary shortcut or
     quick action touched by the redesign.
   - The full navigation path into and out of each changed screen, including system Back,
     predictive Back where available, tab switching, deep links or shortcuts where applicable, and
     returning to an active session without unintentionally ending it.
   - SSH connection and session behavior when a test server is available. Exercise connection
     success, authentication failure, unreachable host, session switching, keyboard visibility,
     rotation, and returning to the app. Never use production hosts or real credentials. If a
     backend or device capability is unavailable, mark that scenario BLOCKED and verify the
     corresponding error or unavailable state instead; do not report it as passed.
   - Light, dark, and AMOLED themes where supported; compact and expanded layouts; large font
     scale; TalkBack labels and focus order on key controls; and reduced-motion behavior.
   - Loading, empty, validation, error, success, and destructive-action feedback on the changed
     flows.

   For every scenario, record PASS, FAIL, or BLOCKED with concise evidence such as the device/API,
   reproduction steps, screenshot, relevant log, or command output. Do not stop at the first
   failure. Capture crashes and ANRs from logs and distinguish an app defect from missing test
   infrastructure.

6. **Fix defects found during verification.** For each reproducible failure, identify the cause,
   implement the smallest appropriate fix, and rerun the failed scenario plus any related regression
   checks. Continue until all runnable scenarios pass or a genuine external blocker is documented.
   Do not hide failures by weakening, skipping, or deleting checks. If a scenario cannot be run,
   state exactly what was unavailable and what evidence you could still verify. Keep a short defect
   log with expected behavior, actual behavior, fix, and retest result.

7. Finish with a summary: what changed per screen, the design and navigation gaps found, E2E
   scenarios passed/failed/blocked, defects fixed and retested, anything intentionally deferred,
   and follow-ups (e.g. RDP/DB session screens needed to make "tap = connect" universal).
