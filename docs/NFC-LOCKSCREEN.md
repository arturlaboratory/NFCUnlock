# NFC и экран блокировки / NFC and the lock screen

## Обычный режим

`MainActivity.startReader()` вызывает `NfcAdapter.enableReaderMode()` с поддержкой NFC-A/B/F/V и отключением системных звуков. Событие `Tag` передаётся в обработчик приложения. `TagActivity` дополнительно объявлена для NFC discovery intents.

## Lock-screen mode

Обычный `enableReaderMode()` не решает задачу получения NFC-тега, когда Android показывает защищённый keyguard. Реализация проекта использует `NfcAdapter.NfcUnlockHandler`:

1. `LockCtl.start()` запускает `LockService`.
2. Сервис работает в отдельном процессе `:nfc`.
3. `LockHandler.register()` получает NFC adapter, находит класс `android.nfc.NfcAdapter$NfcUnlockHandler` через reflection.
4. Создаёт dynamic proxy и вызывает `addNfcUnlockHandler(proxy, techList)`.
5. Callback `onUnlockAttempted(Tag)` извлекает UID и вызывает `Dispatcher.handle(..., true, tag)`.
6. Callback возвращает `false`, то есть не сообщает системе об успешной разблокировке.

Текущая реализация использует технологии NFC-A/B/F/V в списке регистрации. Фактическая совместимость зависит от контроллера, прошивки и системной реализации Android.

## Hidden API caveat

`NfcUnlockHandler` — не обычная публичная API для сторонних приложений. Код обращается к нему через reflection и пытается снять hidden API ограничения. Это хрупкая интеграция: OEM и версии Android могут менять доступность, сигнатуры и поведение.

**Не путать:** приложение реагирует на метку при заблокированном телефоне и запускает заданный сценарий; оно не является заменой системному PIN/паролю/биометрии и не доказывает, что само безопасно разблокирует все устройства.
