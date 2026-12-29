# E2E run — biometric unlock and navigation (2026-10-13)

Environment: Android emulator `Pixel_9_Pro_3` (API 37.1, x86_64, gesture navigation, **software GPU**
(SwiftShader), 1280×2856), debug build. The emulator started with no screen lock and no fingerprint; a device PIN
and two virtual fingerprints (ids 1 and 3) were enrolled during the run through the system screens NexControl
opens. Fingers were touched with `adb emu finger touch <id>`; an unenrolled id is a "not recognised" touch. No
physical phone was available. Screenshots and videos are next to this file. The system's biometric prompt is a
secure window, so screenshots taken while it shows are black; its texts below come from the accessibility tree.

## Part 1: biometric unlock with the PIN

| # | Steps | Result | Evidence |
|---|---|---|---|
| 7 | No fingerprint enrolled: App lock on → PIN 1234 → "Unlock with biometrics?" → *Set up fingerprint* | **PASS**: `ACTION_BIOMETRIC_ENROLL` opened the system flow (backup screen lock, then fingerprint); back in NexControl the step showed *Enable*; one prompt ("Turn on biometric unlock" / "Confirm that it works before NexControl relies on it" / *Cancel*) and a touch switched it on; the card shows *PIN + fingerprint* | `…-biometric-offer-not-enrolled.png`, `…-biometric-offer-enable.png`, `…-settings-app-lock-card.png` |
| 1 | PIN + biometrics on → cold start | **PASS**: splash, then the lock screen, then the prompt by itself ("Unlock NexControl", negative button **Use PIN**); a touch unlocked | `…-lock-cold-start.png` |
| 2 | Cancel the prompt (*Use PIN*) | **PASS**: no message, no second prompt; the PIN pad has focus (PIN typed on a hardware keyboard, Enter unlocked) | — |
| 3 | Lock after *Immediately*, Home, return | **PASS**: the prompt came back by itself on return; a touch unlocked to the screen the user left (also after unlocking the device's own keyguard) | — |
| 4 | 5 unrecognised fingers | **PASS**, see note: *Too many attempts, use your PIN*, no biometric button; the PIN unlocks; the next lock prompts again | `…-lock-biometric-lockout.png` |
| 5 | Enrol another fingerprint in system settings, reopen | **PASS**: no prompt (the key fails to initialise: `KeyPermanentlyInvalidatedException`); *Biometrics were changed on this device. Unlock with your PIN to turn biometric unlock back on.*; after the PIN, "Turn biometric unlock back on?" → *Turn on* → one prompt with the new finger → on again; the new key unlocks | `…-lock-biometrics-changed.png`, `…-biometrics-reenable-offer.png` |
| 6 | Launcher shortcut `rdp` while locked | **PASS**: lock screen and prompt first; after unlock it lands on Connections with the RDP filter and the tab selected | `…-shortcut-after-unlock.png` |
| — | Sensitive action: turn the app lock off | **PASS**: after *Turn off app lock?* the prompt "Confirm it's you / Required for this sensitive action"; *Use PIN* shows the PIN pad dialog (✕); closing it leaves the lock on | `…-sensitive-action-reauth.png` |

Note on row 4: on this Android version, when the lockout happens *inside* the prompt, the system prompt itself
switches to "PIN is required to recover biometrics after too many failed attempts" and asks for the **device**
PIN (it only resets the sensor lockout; the NexControl key still needs a fingerprint). Cancelling that screen is
reported to the app as a cancel, so NexControl shows its PIN pad without the lockout message. A prompt requested
while the sensor is locked out returns `ERROR_LOCKOUT` to the app, which then shows the message and hides the
button until the PIN is used; that is the state in the screenshot. The sensor lockout of the emulator lasts 5 s.

No content was drawn before the lock: frames captured during cold starts show the splash, then the background
colour, then the lock screen.

## Part 2: navigation

The recordings (`.mp4`) named below are not part of this repository.

| Check | Result | Evidence |
|---|---|---|
| Each quick action (and Back) | **PASS**: Remote desktop, SQL, Devices, Web pages, Add connection switch tabs (bar item follows; Add connection opens the kind picker); SSH pushes the hub while the bar slides away; Back always returns to Home | `navigation-2026-10-13.mp4` |
| Slow predictive back from a tab | **PASS**: the real Home screen is previewed (fade-through scrubbed by the finger), no window shrink | `…-predictive-back-tab.png` |
| Slow predictive back from a push (SSH hub) | **PASS**: Home slides in from the start and fades in under the finger; cancelling keeps the hub | `…-predictive-back-push.png` |
| Slow predictive back from a modal (new connection) | **PASS**: the Connections tab comes down from above (shared axis Y mirrored); ✕ instead of ← | `…-predictive-back-modal.png`, `…-editor-new-connection-close.png` |
| Back with unsaved changes in the editor | **PASS**: the editor does not preview the screen behind; releasing shows *Discard changes?* | `…-editor-back-unsaved-dialog.png` |
| Reduced motion, AMOLED | **PASS**: switches within one or two frames (90 ms crossfade); background stays black; frame brightness 6.5–13.6 (no spike) | `navigation-2026-10-13-amoled-reduced-motion.mp4` |
| Dark theme, no flashes | **PASS**: frame brightness 16.7–27.2 over the whole quick-action run, no frame brighter than 3× the median | `navigation-2026-10-13.mp4` |
| Motion itself | **PASS** at 5× animator duration scale: fade through with scale between tabs, shared axis X for the SSH hub (and its mirror on Back), bar sliding down with a fade in step | `navigation-2026-10-13-slow-x5.mp4` |

Limits seen on this emulator:
- With the software GPU, the first composition of a screen opened for the first time (for example the SSH hub)
  can take longer than the 300 ms transition, so at normal speed the move looks like a cut; the 5× recording
  shows the motion. A phone GPU has to confirm the normal-speed look.
- During a predictive back gesture from a full-screen destination to a tab, the bottom bar returns when the
  gesture commits (it slides in then); it does not follow the finger.
- Not verified: a physical phone, face unlock (the emulator only has a fingerprint sensor, so the face wording,
  the generic icon and the "Face unlock on this phone isn't secure enough" note are covered by unit tests only),
  the navigation rail on a tablet, and the Android 8–10 key path (`setUserAuthenticationValidityDurationSeconds(-1)`
  instead of `setUserAuthenticationParameters`).
