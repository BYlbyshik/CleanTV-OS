# CatTV Installer · 0.1.0

[Скачать APK для телефона](https://github.com/BYlbyshik/CleanTV-OS/releases/download/installer-v0.1.0/CatTV-Installer-0.1.0.apk) · [English](#english) · [Лицензии и сборка библиотек](DEPENDENCIES.md)

Установка и обновление CatTV на Android TV с Android-телефона без компьютера. Телефону нужен Android 8 или новее. Для CatTV на телевизоре нужны Android 6 или новее и доступный владельцу сетевой ADB. На некоторых прошивках сетевую отладку нельзя включить без компьютера. Одной версии Android 11 недостаточно для гарантии сопряжения по коду.

<img src="../docs/images/phone.png" alt="Установщик показывает проверенный выпуск и версию на тестовом устройстве" width="320">

1. Установите APK **CatTV Installer** на телефон. Если Android запросит разрешение на установку из этого источника, дайте его только для этой установки, затем отключите. Подключите телефон и ТВ к одной доверенной сети Wi-Fi. Телевизор также может быть подключён к роутеру кабелем.
2. Нажмите **Скачать и проверить**. Интернет нужен телефону для связи с GitHub. Каталог учитывает и предварительные выпуски лаунчера. Если GitHub ограничил запросы, повторите позже.
3. На телевизоре откройте настройки разработчика. Если они скрыты, во многих сборках Android TV их открывают семью нажатиями на пункт «Сборка» в разделе «Об устройстве». Включите отладку по сети, если она доступна. Введите локальный IPv4 телевизора и порт подключения. Для обычного ADB часто используется 5555.
4. Если ТВ предлагает беспроводное сопряжение по коду, откройте его на ТВ. В разделе **Сопряжение** на телефоне укажите временный порт и шесть цифр. Затем в основном поле **Порт ADB** используйте порт подключения с главного экрана беспроводной отладки.
5. Нажмите **Проверить подключение**, разрешите на ТВ подключение только своего телефона. Сверьте модель, IP и версию. Нажмите **Установить на ТВ** или **Обновить на ТВ** и подтвердите действие. Оставьте приложение открытым до проверки результата. Если произошёл обрыв, сначала проверьте подключение и установленную версию ещё раз.
6. Выключите отладку на ТВ. Откройте CatTV с пульта. [Выбор домашнего экрана и возврат штатного](../launcher/STARTUP.md) выполняются на самом ТВ. Если подпись старой установки другая, обновление блокируется. Не удаляйте активный домашний экран, пока не вернули заводской и не сохранили настройки.

## Что делает приложение

- Только по запросу получает список выпусков `BYlbyshik/CleanTV-OS` по HTTPS. Выбирает наибольший числовой тег `launcher-vX.Y.Z` от 0.3.0. При неоднозначных данных, недоступном файле или слишком большом списке выпусков прекращает загрузку. Ограничения составляют 6 страниц по 30 выпусков и 15 МиБ на APK.
- Сверяет размер, SHA-256 по GitHub или SHA256SUMS, проверяет APK через Android apksig, закреплённый сертификат, пакет `org.cleantv.launcher` и версию. Перед передачей проверка повторяется. Контрольная сумма сертификата SHA-256 — `c22f578f75cac537cc67733cc07a7931266bf48d6c2f6cd67f5b58226faccff6`.
- Подключается только к введённому частному IPv4 и порту 1024–65535. Читает модель, API и сведения о пакете CatTV. Перед отправкой повторно сверяет их, передаёт APK прямо системному установщику и проверяет итоговые versionCode и versionName. Повторная установка той же сборки и понижение версии заблокированы.
- В телефоне нет пульта, терминала, установки произвольных APK, управления HOME, сканирования сети, фонового автообновления и аналитики. Единственное разрешение — INTERNET. Файл временно хранится в закрытом кэше. Код сопряжения и IP не записываются на диск приложением. Ключ ADB хранится в Android Keystore.
- ADB даёт широкие права. Используйте только свою доверенную сеть. Старый сетевой ADB не шифрует трафик. Библиотека LibADB не закрепляет сертификат конкретного телевизора. Совпадение модели и адреса само по себе не доказывает личность устройства. Если порт сопряжения перепутан с портом подключения и повторное сопряжение недоступно, полностью закройте установщик и получите новый код.

## English

[Download the Android phone APK](https://github.com/BYlbyshik/CleanTV-OS/releases/download/installer-v0.1.0/CatTV-Installer-0.1.0.apk). Requires Android 8+ on the phone and Android 6+ with network ADB on the TV. Some vendors disable network debugging or require a computer to enable it. Use a trusted local network. Traditional ADB over TCP is unencrypted and LibADB does not pin the TV certificate.

1. Install CatTV Installer on your phone. Revoke any temporary sideload permission afterwards. Connect both devices to the same trusted LAN. Tap **Download and verify**. The highest numeric launcher release on GitHub, including previews, is selected.
2. Enable network debugging on the TV. Enter its private IPv4 address and connection port, often 5555. For wireless debugging with a pairing code, use the temporary port and six digits under pairing. Then use the main connection port for the TV check.
3. Approve only your phone on the TV. Check the detected model, address and existing version, confirm installation or update, and wait for version verification. Disable debugging afterwards. Start CatTV with the TV remote. [Set HOME or restore the original launcher](../launcher/STARTUP.md) on the TV.
4. The phone verifies SHA-256, APK signature, the pinned signer, package and version. It prevents reinstalls and downgrades. There are no remote controls, shell console, arbitrary APK selection, device discovery or background updates. The ADB key stays in Android Keystore.

## Build and tests

Use JDK 21, Android SDK 35, build tools 35 and the included Gradle wrapper. Set `ANDROID_HOME` and use the following commands in the repository root. On Windows use `gradlew.bat` instead of `bash gradlew`. For Windows paths containing non-ASCII characters, copy the phone directory to an ASCII-only path first.

```sh
cd phone
bash gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Debug and unsigned release outputs are in `app/build/outputs/apk/`. Sign your own distribution with your own key. The launcher's pinned signing certificate is separate from the signing identity of the phone package. See [runtime components, matching source archives and relinking](DEPENDENCIES.md) and [full notices](app/src/main/assets/third-party.txt). The GitHub release includes dependency sources and checksums. The source tag is `installer-v0.1.0`.

See the [test report](../docs/TESTING.md#cattv-installer-010) for results and hardware limitations.
