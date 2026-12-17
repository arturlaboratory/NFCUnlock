# Сайты и Custom Tabs / Website shortcuts and Custom Tabs

## Реальный механизм

`Shortcuts.pin()` использует Android `ShortcutManager.requestPinShortcut()` для предложения закрепить ярлык на домашнем экране. Нажатие ярлыка открывает `SiteActivity`, которая находит сохранённый макрос, записывает пару browser package + URL через `Store.setSite()` и запускает:

```kotlin
CustomTabsIntent.Builder()
    .setShowTitle(true)
    .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
    .build()
```

Далее задаётся package выбранного браузера и вызывается `launchUrl()`.

## Как это связано с NFC

`Dispatcher` сравнивает текущее foreground-приложение с package name браузера. Сохранённая website state содержит URL. Если активность выглядит как Custom Tab (или отключена строгая проверка вкладки), выбирается макрос с совпадающим URL. После закрытия браузера сохранённое состояние очищается при следующем событии, когда foreground package уже другой.

## Не является встроенным браузером

Custom Tabs — API AndroidX Browser, отображающий сайт с помощью поддерживающего браузера. Это не WebView внутри NFC Unlock, не отдельный Chromium, и не копия браузера, которую приложение самостоятельно поддерживает. Cookies и вход в аккаунт обычно принадлежат выбранному браузеру.
