# Screenshots

`before/` – the baseline build (`fd0329c`) on the `NexE2E` emulator. `after/` – the redesigned screens, captured
during the E2E run of 2026-10-17 (`docs/e2e/2026-10-17-ui-overhaul.md`).

| Screen | Before | After |
|---|---|---|
| Home (empty) | `before/home-empty.png` | `after/home-empty.png` |
| Home (with data) | `before/home.png` | `after/home.png`, `after/home-active-session.png`, `after/home-font-1.5x.png` |
| Connections | `before/d1-add-connection-crash.png` (crash with a favourite) | `after/connections.png`, `after/connections-folder.png`, `after/connections-active-bar.png`, `after/connections-no-results.png`, `after/delete-undo-snackbar.png`, `after/move-to-folder-sheet.png` |
| Kind picker | `before/kind-picker.png` | `after/kind-picker.png` |
| Editor | `before/editor-new-ssh.png` | `after/editor-new-ssh.png`, `after/editor-validation.png`, `after/editor-discard-dialog.png` |
| SSH | `before/ssh-hub.png` | `after/ssh-connected.png`, `after/ssh-tab-menu.png`, `after/ssh-new-session-sheet.png`, `after/ssh-hostkey.png`, `after/ssh-auth-failed.png`, `after/ssh-unreachable-timeout.png`, `after/ssh-failed-keyboard.png`, `after/ssh-session-ended.png`, `after/ssh-landscape-keyboard.png`, `after/ssh-connecting-dark-amber.png` |
| Settings | `before/settings.png` | `after/settings.png`, `after/settings-amoled-amber.png` |
| Tablet | – | `after/tablet-connections-empty-pane.png`, `after/tablet-connections-edit-pane.png` |

Onboarding is not captured: *Hide content in app switcher* (FLAG_SECURE) is on by default on a fresh install.
`after/d4-failed-card-clipped-before-fix.png` shows defect D4 before its fix.
