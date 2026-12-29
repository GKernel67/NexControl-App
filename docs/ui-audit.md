# UI audit (selection controls)

Rule: on/off → checkbox/switch · 2–4 short options → segmented · small presets → chips · numeric range → slider · many/dynamic → dropdown/sheet.

| Screen | Control | Before | After |
|---|---|---|---|
| Editor | Password / ask / saved | OptionSelector (3 modes) | Password field + "ask every time" checkbox + saved-password picker/chip ✅ |
| Editor | SSH auth type | OptionSelector | Segmented (Password · Key · Interactive) ✅ |
| Editor | Private key source | OptionSelector | Paste / Import / Generate chips + saved-key picker; passphrase behind checkbox ✅ |
| Editor | Environment | OptionSelector | Coloured chips (prod emphasised) ✅ |
| Editor | Tags | comma text field | Chip input ✅ |
| Editor | Favourite | switch row at bottom | Star in app bar ✅ |
| Editor | Delete | button at end of form | App-bar overflow ✅ |
| Editor | Description | always visible | Collapsed "Notes" ✅ |
| Editor | Advanced toggle | bare TextButton | `ExpandableSection` with summary, animated chevron, TalkBack state ✅ |
| Editor | Keep-alive / timeouts / scrollback / query timeout | OptionSelector | Chips ✅ |
| Editor | Font size | OptionSelector (≈17 items) | Slider ✅ |
| Editor | RDP colour depth | OptionSelector | Chips ✅ |
| Editor | RDP security / input mode / audio | OptionSelector | Segmented ✅ |
| Editor | SSL mode | OptionSelector | Chips ✅ |
| Editor | Folder, DB engine, hub type, terminal type, colour scheme, RDP resolution, Redis DB | OptionSelector | kept (many/dynamic options). Colour-scheme swatches deferred (palette lives in `feature:ssh`) |
| Editor | Host field paste split | split on any multi-character change | split on paste into an empty field or when leaving the field (Gboard composition lost characters, D2) ✅ |
| Editor | Test / Save | inline section / top bar | Sticky bottom bar that rises with the keyboard; Save is in the top bar only while a short window (phone in landscape) shows the keyboard ✅ |
| Settings | Theme mode (4) | OptionSelector | Visual cards with live mini-screen swatches (`ChoiceCards` + `ThemeModeSwatch`) ✅ |
| Settings | Accent palette (4) | OptionSelector | Colour discs (`PaletteChoice`) ✅ |
| Settings | Lock timeout (5 presets) | OptionSelector | Chips ✅ |
| Settings | Back arrow on a top-level tab | always shown | removed ✅ |
| Settings | Clear command history | immediate | Undo snackbar, deleted when it closes ✅ |
| Credentials | Generate key | Extended FAB (label missing for TalkBack, D6) | `NexExtendedFab` ✅; name dialog kept (text input) |
| Backup, PIN setup | text inputs, PIN pad | — | kept: no selection controls to convert |
| Connections | Folder name dialog | AlertDialog with a text field | kept (text input dialogs stay dialogs) |
| Connections | Folder delete | ConfirmationDialog | kept: re-parenting cannot be undone exactly |
| Connections | Connection delete | ConfirmationDialog | Undo snackbar, swipe-to-delete ✅ |
| Connections | Move to folder | AlertDialog, hard-coded "✓" | `NexBottomSheet` + `SheetOption` with a selected check ✅ |
| Connections | Kind picker | ModalBottomSheet | `NexBottomSheet` with kind tiles ✅ |
| SSH | New session picker | AlertDialog | Bottom sheet, Quick connect first ✅ |
| SSH | Quick connect | text input dialog | kept (single text input) |
| SSH | Session actions | 12-item overflow | long-press on the session tab (+ TalkBack action); overflow keeps terminal actions and A−/A+ ✅ |
| Onboarding | "Step x of y", Skip as TextButton | text | `PageIndicator` dots, pager, persistent Skip ✅ |
| Editor | IoT hub type (2 options) | OptionSelector, MQTT default | Segmented, Home Assistant default, port follows ✅ |
| Hub (new) | Domain filter | — | Filter chips ✅ |
| Hub (new) | Entity controls | — | Sheet: switch, sliders sent on release, chips (fan speed, HVAC mode), stepper (target temperature), colour discs, buttons; unlock confirmation ✅ |
| Devices (new) | Power | — | Switch per device (acts through the hub) ✅ |

## Menus and buttons

- A menu is a `NexDropdownMenu` in a `Box` with just the button that opens it. It opens at the edge of its parent, so directly in an app bar's actions it lands under the first action.
- A dropdown field's menu is as wide as the field, with the current choice checked.
- The RDP ⋮ menu uses two columns on a phone in landscape, so *Disconnect* is in sight without scrolling.
- Paired buttons: the way out on the left, the main action on the right (dialogs, session-ended cards).
- Screens with text fields: `Modifier.padding(padding).consumeWindowInsets(padding).imePadding()`. Without the middle part the navigation bar is counted twice and leaves a gap above the keyboard.
- A screen that embeds an Android view with keyboard input calls `HideKeyboardOnLeave()`; otherwise the keyboard stays open over the next screen's navigation bar.
- Phone in landscape (under 480 dp high): the tabs are a side rail, the floating button is its icon alone, and an empty state drops its illustration and scrolls.
