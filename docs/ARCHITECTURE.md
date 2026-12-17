# Архитектура / Architecture

## Основные компоненты

| Компонент | Роль |
|---|---|
| `MainActivity` | UI на Jetpack Compose, reader mode, управление настройками |
| `TagActivity` | Невидимая Activity для NFC intents в разблокированном состоянии |
| `LockService` | Foreground service в процессе `:nfc`, держит lock-screen handler |
| `LockHandler` | Reflection-доступ к `NfcAdapter.NfcUnlockHandler` |
| `Dispatcher` | Выбор правила, проверка ограничений, запуск действия |
| `Su` | Проверка root, shell-команды, определение foreground app, запуск скриптов |
| `RecorderService` | Floating overlay и запись сенсорных событий через `getevent` |
| `Security` | Чтение/запись/проверка NDEF-кода метки |
| `Store` | Локальная конфигурация в `filesDir/cfg.json` |
| `SiteActivity` | Открытие URL в Custom Tab |
| `Shortcuts` | Создание/обновление ярлыков Android |

## Event flow

1. NFC adapter detects a tag.
2. The visible reader mode, NFC intent activity, or lock-screen handler receives the event.
3. The tag UID is normalized; duplicate and cooldown guards are applied.
4. Dispatcher determines whether keyguard is active.
5. If unlocked, it checks the foreground package and matching macros.
6. If no app macro matches, it evaluates the configured general unlock rule.
7. If a link requires verification, the NDEF code is read and compared.
8. The chosen shell script is launched through `su -c`.
9. A local event log entry is stored.

## Configuration model

- `NfcTag`: internal ID, display name, UID, optional code.
- `Link`: tag ID plus `req` flag indicating whether the NDEF code is required.
- `Macro`: ID, name, Android package, display label, tag links, shell script, enabled flag, pause multiplier, optional URL.
- `Unlock`: enabled flag, lock-state condition, shell script, linked tags.

The store is JSON-backed because the UI and NFC service run in separate processes. A file lock and temporary-file rename reduce concurrent write conflicts.
