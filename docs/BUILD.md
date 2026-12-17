# Сборка / Build

## Toolchain

Исходный Gradle-проект задаёт:
- Android Gradle Plugin 8.7.3
- Kotlin 2.0.21
- Gradle 8.9 (используется скриптом `build.bat`)
- JDK 17
- compileSdk 35 / Build Tools 35.0.0
- minSdk 33 / targetSdk 35

## Windows quick build

1. Установите/подготовьте Windows и стабильное подключение к интернету.
2. Откройте корень проекта.
3. Запустите `build.bat`.
4. Скрипт скачивает JDK 17, Gradle 8.9 и Android command-line tools в локальную папку `.tools`.
5. Скрипт устанавливает `platform-tools`, Android Platform 35 и Build Tools 35.0.0, принимает SDK licenses, создаёт локальный `local.properties`.
6. Запускает `assembleRelease`.
7. Копирует результат в `NFC-Unlock.apk`.

Скрипт предназначен для Windows x64 и загружает инструменты из внешних источников. Перед запуском изучите его содержимое и проверяйте происхождение скачиваемых компонентов.

## Manual Gradle build

При установленном JDK 17 и Android SDK:
```bash
gradle --version
gradle assembleDebug
gradle assembleRelease
```

Для Android Studio: откройте корневую папку проекта и дождитесь Gradle sync. При необходимости укажите SDK path локально; `local.properties` не коммитится.

## Signing warning

В `app/build.gradle.kts` release build использует Gradle debug signing config. Это удобно для локальной установки/обновления на тестовом устройстве, но не подходит для публикации как production app. Для распространения настройте собственный защищённый release keystore, храните его вне репозитория и подпишите сборку своим ключом.

## Testing checklist

- Проверить установку и запуск на Android 13+.
- Проверить наличие/включение NFC и чтение обычной метки.
- Проверить root grant и журнал статуса lock service.
- Проверить локскрин отдельно на целевой прошивке.
- Проверить макрос на тестовом приложении с безопасным сценарием.
- Проверить Custom Tab с установленным совместимым браузером.
