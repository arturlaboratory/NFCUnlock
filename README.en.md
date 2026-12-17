# NFC Unlock — NFC-triggered Android automation

**An Android app that associates NFC tags with lock-screen actions, app-specific macros, and website shortcuts.**

[Русский README](README.ru.md) · [Main page](README.md)

> **Root access is required.** This is not a regular unprivileged NFC reader. Root is used for shell input automation, low-level touch recording, privileged permission/app-op changes, and the lock-screen NFC integration described below.

## Implemented features

- Read NFC tag UIDs and register named tags.
- Bind tags to a lock-screen action or application macro.
- Receive lock-screen tag events through a reflective call to Android's hidden `NfcUnlockHandler` interface (device and OS dependent).
- Record taps and swipes with a floating recorder using `getevent`, then replay them using `input tap` / `input swipe`.
- Adjust macro pauses with a speed multiplier.
- Create home-screen website shortcuts that open in an installed browser's Android Custom Tab.
- Associate NFC macros with the browser package and the URL opened from a shortcut.
- View event logs and export/import local configuration.

## Screenshots

All screenshots below were copied from the supplied archive without editing.

| Screenshot | Screenshot |
|---|---|
| ![Screenshot 1](docs/media/Screenshot_20261218-000227.png) | ![Screenshot 2](docs/media/Screenshot_20261218-000233.png) |
| ![Screenshot 3](docs/media/Screenshot_20261218-000238.png) | ![Screenshot 4](docs/media/Screenshot_20261218-000246.png) |
| ![Screenshot 5](docs/media/Screenshot_20261218-000250.png) | ![Screenshot 6](docs/media/Screenshot_20261218-000252.png) |

![Screenshot 7](docs/media/Screenshot_20261218-000352.png)

### Demo

![Demo GIF](docs/media/demo.gif)

## Architecture overview

### NFC access

When the app is visible, `MainActivity` enables `NfcAdapter.enableReaderMode()` and receives a `Tag`. `TagActivity` is also declared for `TECH_DISCOVERED`, `TAG_DISCOVERED`, and the custom NDEF MIME type `application/vnd.nfcunlock`. The dispatcher normalizes the tag UID to hexadecimal and evaluates the configured rules.

Android's NFC APIs provide tag discovery and access to supported technologies such as `Ndef` and `NdefFormatable`. They do not provide universal access to protected sectors of every NFC card.

### Lock-screen NFC handler

Android normally restricts delivery of NFC tag events to ordinary apps while the secure keyguard is showing. This project reflectively accesses the non-SDK / `@SystemApi` interface `NfcAdapter.NfcUnlockHandler` from `LockHandler`, registering it with `addNfcUnlockHandler(...)`.

`LockService` runs in a separate `:nfc` process as a foreground service. Its callback receives a `Tag`, extracts the UID and calls `Dispatcher.handle(..., forceLocked = true, tag = tag)`. The handler returns `false`; the app uses the tag as a trigger and does not claim to unlock Android by itself.

The implementation attempts to grant `WRITE_SECURE_SETTINGS` and changes global hidden-API policy settings when reflection is blocked. These operations are firmware- and Android-version-dependent. Root does not turn a hidden interface into a stable public API.

### Dispatcher

`Dispatcher` applies cooldown and duplicate-event suppression, determines lock state, checks the lock-screen toggle, chooses a matching foreground-app macro when unlocked, falls back to the general unlock rule, verifies an optional NDEF code, then launches the selected script through `Su.runScript()` and logs the event.

### Macros and touch emulation

`RecorderService` displays a floating control panel and records touchscreen input events with `getevent -lt` under root. It converts short touches into `input tap x y`, drags into `input swipe x1 y1 x2 y2 duration`, and stores delays as `sleep` commands. Scripts are executed through `su -c`.

This is coordinate-based automation, not semantic UI automation. Resolution, orientation, display scaling, popups, and app UI changes can invalidate a recording.

### Websites and the compact browser surface

Website shortcuts are implemented with `androidx.browser.customtabs.CustomTabsIntent`. `SiteActivity` stores the browser package and URL, then opens the URL in a Custom Tab. The browser typically supplies its own cookies and logged-in session.

This project does **not** embed a WebView or ship a separate browser engine. It opens a compact Custom Tab in an installed browser. The app remembers the browser/URL context so a tag event can select the corresponding site macro, subject to the configured Custom Tab activity check.

## Why root is needed

- `su -c` runs macro and unlock scripts with root privileges.
- `input` simulates taps, swipes and key events.
- `getevent` records low-level touchscreen events.
- `pm grant` and `appops` attempt to grant protected permissions and app-ops.
- `settings put global hidden_api_policy` changes hidden-API enforcement for the lock-screen handler.
- `dumpsys` supports diagnostics and foreground-app detection.

See [ROOT-AND-PERMISSIONS.md](docs/ROOT-AND-PERMISSIONS.md).

## Requirements and build

- Android 13 / API 33 or newer (`minSdk = 33`).
- NFC-capable device.
- Root access and a working `su` implementation (for example, Magisk).
- JDK 17, Android SDK Platform 35, Build Tools 35.0.0, Gradle 8.9.
- On Windows, run `build.bat` from the project root. It downloads the required toolchain components and runs `assembleRelease`.

See [BUILD.md](docs/BUILD.md).

## Security and limitations

- The optional tag code is plain readable NDEF data, not cryptographic authentication.
- A tag UID is not a robust authenticity guarantee.
- Imported scripts execute as root. Only import configurations you trust.
- Unlock scripts may contain credentials in plaintext; never publish real secrets.
- The lock-screen handler depends on hidden Android APIs and may break on OS/OEM updates.
- Custom Tabs are not an embedded WebView.
- This packaging task did not perform a fresh build or device test.

See [SECURITY.md](docs/SECURITY.md).
