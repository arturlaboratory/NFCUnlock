# NFC Unlock

**Android NFC automation with lock-screen tag handling, root-powered macros, and website shortcuts.**

[Русская версия](README.ru.md) · [English documentation](README.en.md)

> **Root required.** This project is designed for advanced Android users with a rooted device (for example, Magisk). Root is used for shell-level input automation, touch-event recording, privileged permission grants, and the lock-screen NFC integration described below. It is not a normal unprivileged NFC utility.

## At a glance

- Register NFC tags by UID and optionally associate a readable NDEF code.
- Bind tags to a lock-screen action or app-specific macros.
- Use a hidden Android NFC unlock-handler interface to receive tag events while the keyguard is showing (device/OS dependent).
- Record taps and swipes with a floating recorder, then replay them with Android's `input` shell command.
- Launch a website shortcut in a browser Custom Tab and associate macros with that browser/site context.
- Review an event log, export/import configuration, and run diagnostics.

## Screenshots

The images below are copied unchanged from the supplied screenshots archive.

| Tag / app interface | Lock-screen and macro configuration |
|---|---|
| ![Screenshot 1](docs/media/Screenshot_20261218-000227.png) | ![Screenshot 2](docs/media/Screenshot_20261218-000233.png) |
| ![Screenshot 3](docs/media/Screenshot_20261218-000238.png) | ![Screenshot 4](docs/media/Screenshot_20261218-000246.png) |
| ![Screenshot 5](docs/media/Screenshot_20261218-000250.png) | ![Screenshot 6](docs/media/Screenshot_20261218-000252.png) |

[Additional screenshot](docs/media/Screenshot_20261218-000352.png)

### Demo clip

![Demo](docs/media/demo.gif)

## Important limitations and security notes

- The lock-screen handler relies on a non-SDK / `@SystemApi` Android interface accessed reflectively. It is not a stable public Android SDK contract. Android updates, OEM firmware, NFC service behavior, hidden-API enforcement, and device policy can break it.
- A successful root check does **not** guarantee lock-screen NFC support on every phone.
- The optional tag "code" is stored as ordinary readable NDEF data. It is not cryptographic authentication, is not encrypted, and can be copied or rewritten by compatible NFC tools. UID-based checks are also not a secure identity proof: some tag technologies can be cloned or emulate identifiers.
- Macro scripts are executed through `su -c`. Treat imported configurations and scripts as trusted code only. A malicious script can execute arbitrary commands with root privileges.
- The current website flow uses **AndroidX Browser Custom Tabs** in an installed browser. It is a compact browser surface that typically shares browser cookies/session state; it is **not** an embedded WebView, not a private browser engine bundled in this app, and does not guarantee a particular browser implementation.
- Unlock scripts may contain PINs, patterns or other sensitive values. Do not export/share configs containing secrets. Prefer not to automate lock credentials; use at your own risk.
- The supplied release build in the source archive was signed with the Gradle debug signing configuration. It is for testing, not a production distribution artifact.

## Documentation

- [Русский README — подробное описание](README.ru.md)
- [English README — detailed guide](README.en.md)
- [Architecture and execution flow](docs/ARCHITECTURE.md)
- [Root permissions and rationale](docs/ROOT-AND-PERMISSIONS.md)
- [NFC behavior and lock-screen API](docs/NFC-LOCKSCREEN.md)
- [Macro format and recorder](docs/MACROS.md)
- [Website shortcuts / Custom Tabs](docs/WEBSITE-SHORTCUTS.md)
- [Security model and limitations](docs/SECURITY.md)
- [Build instructions](docs/BUILD.md)

## Project status

The repository is a source snapshot prepared from the supplied project archive. It has not been independently built or tested as part of packaging. Hardware- and OS-specific behavior must be validated on the target device.

---

## Contact

Have questions, found a bug, or want to discuss collaboration?

**Developer:** Artur

**Email:** [arturdevelop@outlook.com](mailto:arturdevelop@outlook.com)

Feel free to contact me regarding bug reports, suggestions, improvements, or collaboration opportunities.

---

## Контакты

Есть вопросы, нашли ошибку или хотите обсудить сотрудничество?

**Разработчик:** Artur

**Электронная почта:** [arturdevelop@outlook.com](mailto:arturdevelop@outlook.com)

Буду рад сообщениям об ошибках, предложениям по улучшению проекта и предложениям о сотрудничестве.
