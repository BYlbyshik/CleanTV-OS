# CatTV

**0.3.6** · В [плане настройки](ASSISTANT.md) на MiTV-MSSP3 появились Xiaomi Statistic, Google Feedback и [проверка отключённых пакетов при старте](BACKGROUND.md#проверка-при-загрузке). Включённый вручную пакет из списка может снова отключиться. Для Android 11 добавлен [запуск через ADB](STARTUP.md) без доступа поверх окон.

**0.3.6** · The [setup plan](ASSISTANT.md#english-summary) on MiTV-MSSP3 adds Xiaomi Statistic, Google Feedback and [startup checks](BACKGROUND.md#startup-checks). Listed apps you re-enable manually may be disabled again. Android 11 also supports [Launch via ADB](STARTUP.md#english) without overlay access.

**0.3.5** · Откройте **Автонастройка → Запуск и ADB → Настроить через ADB**. Лаунчер сам проверит доступные изменения. Кнопкой ОК можно снять выбор. Нажмите **Применить** и проверьте результат каждого шага. [Настройка и откат](ASSISTANT.md).

**0.3.5** · Open **Auto setup → Startup and ADB → Set up via ADB**. Press OK to toggle a change. Choose **Apply** and review each result. [Setup and recovery](ASSISTANT.md#english-summary).

**0.3.4** · В [анализе процессов](BACKGROUND.md) на MiTV-MSSP3 доступны PatchWall, Xiaomi TV+ и отдельный выбор каналов PatchWall. Убрана дополнительная задержка при загрузке. Для Android 11 добавлен [быстрый возврат через ADB](STARTUP.md) с отдельным согласием.

**0.3.4** · [Process analysis](BACKGROUND.md#english) on MiTV-MSSP3 now supports PatchWall, Xiaomi TV+ and a separate choice for PatchWall channels. Boot launch no longer waits five extra seconds. Android 11 has an opt-in [quick return via local ADB](STARTUP.md#english).

**0.3.3** · Если на ТВ не открывается раздел специальных возможностей, в [настройках запуска](STARTUP.md) есть ручной путь и режим реакции на сигнал кнопки «Домой». В [анализе процессов](BACKGROUND.md) на MiTV-MSSP3 доступны отдельные подтверждаемые изменения для рекомендаций Android TV и аналитики Xiaomi. Автоочистка пользовательских приложений не меняет системные пакеты.

**0.3.3** · If the TV cannot open accessibility settings directly, [Startup](STARTUP.md#english) explains the manual route and a separate Home button fallback. [Process analysis](BACKGROUND.md#english) on MiTV-MSSP3 now provides explicit, reversible changes to Android TV recommendations and Xiaomi analytics. AutoCare never changes system packages.

**0.3.2** · Откройте **Автонастройка → Запуск и ADB**. Вверху указаны название и пакет фактического HOME. Выберите CatTV в Android и проверьте кнопку «Домой». Если ТВ возвращает штатный экран, есть отдельная опция **Возврат в CatTV** для Android 7+ на совместимых системах. По умолчанию она выключена.

**0.3.2** · Open **Auto setup → Startup and ADB** to check the resolved Home package. Set CatTV as Home in Android and test your remote. On compatible Android 7+ devices, **Return to CatTV** provides a separate, opt-in fallback.

Android может показать предупреждение о широких правах службы специальных возможностей. Режим нужен только при проблемах со штатным назначением HOME. [Фильтр событий](app/src/main/res/xml/return_home.xml) исключает чтение дерева окон, перехват кнопок и выполнение жестов. [Обработчик](app/src/main/java/org/cleantv/launcher/HomeReturnService.kt) сверяет имя пакета и класс окна с выбранной системной активностью HOME. Явный выход из лаунчера приостанавливает возврат на 15 секунд.

Android may display a broad accessibility warning. This service is optional. Its [event filter](app/src/main/res/xml/return_home.xml) does not enable reading window contents, filtering keys or performing gestures. The [handler](app/src/main/java/org/cleantv/launcher/HomeReturnService.kt) checks the selected stock HOME package and activity. Explicitly exiting CatTV pauses return for 15 seconds.

[Запуск и возврат / Home and startup](STARTUP.md) · [Фоновые приложения / Background apps](BACKGROUND.md) · [Диагностика / Diagnostics](DIAGNOSTICS.md)

Дополнительный запуск после полной загрузки использует `RECEIVE_BOOT_COMPLETED`. На Android 10+ для обычного дополнительного запуска нужен доступ `SYSTEM_ALERT_WINDOW`. CatTV не рисует поверх окон. На Android 11 с распознанным штатным HOME доступен отдельный **Запуск через ADB**. Для него и проверки пакетов при старте нужен заранее авторизованный локальный ADB. Обычный HOME и запуск с разрешением поверх окон не ждут ADB.

Optional boot launch uses `RECEIVE_BOOT_COMPLETED`. On Android 10+ the standard fallback requires `SYSTEM_ALERT_WINDOW`. CatTV draws no overlay. On Android 11 with a recognized stock Home, **Launch via ADB** is a separate option. Both this option and startup package checks require previously authorized local ADB. Normal Home and the overlay-based fallback start independently of ADB.

Домашний экран Android TV на Kotlin и Android Views. Поддерживаются Android 6.0 (API 23) и новее, русский и английский языки.

**Обновление с CleanTV Launcher.** Изменилось название приложения. Пакет `org.cleantv.launcher`, компонент `org.cleantv.launcher/.MainActivity` и ключ подписи выпуска остались прежними. Установите CatTV поверх предыдущего выпуска без удаления приложения или очистки данных, чтобы сохранить настройки.

## Пульт и настройка

Шестерёнка открывает [панель управления ТВ](CONTROLS.md). Там доступны источники сигнала, аудиовыходы, доступные системные меню и [сетевая изоляция](PRIVACY.md). Для смены входа и выбора аудиоустройства необходима поддержка со стороны прошивки. Для VPN нужна авторизация в Android. Только при работающей изоляции используется отдельная служба переднего плана.

Откройте «Автонастройку» с главного экрана или из меню. [Руководство](ASSISTANT.md) описывает выбор HOME, локальную отладку, профили анимаций и выбор фоновых приложений. Удалять заводской лаунчер или получать root не требуется.

По умолчанию CatTV использует тёплую тему **«Бежевая»** и цвет **«Карамель»**. При первом обновлении новое оформление заменяет прежнюю стандартную пару «Тёмная» и «Мята», если вы оставили её без изменений. Другие сочетания сохраняются. Чтобы вернуть прежний вид, в [меню оформления](PERSONALISATION.md) откройте **Тема и обои** и выберите «Тёмная» в пункте **Тема**, а затем «Мята» в пункте **Цвет**.

* Нажмите ↑ с первого ряда, чтобы выбрать «Избранное», «Приложения», «Источники», оформление или системные настройки. Нажмите OK для открытия, ↓ для возврата к плиткам.
* Удерживайте OK на приложении или нажмите Menu. В меню доступны избранное, перемещение, скрытие и системные сведения. При перемещении используйте стрелки, OK для сохранения, «Назад» для отмены.
* В «Оформлении» можно вернуть скрытые приложения, выбрать от 3 до 7 колонок, высоту плиток, тему, цвет, анимацию и локальную фотографию. При отсутствии системного выбора документов собственные обои недоступны.
* Сетка показывает доступные для запуска приложения текущего пользователя. Если у приложения есть версии интерфейса для ТВ и телефона, открывается ТВ-версия. Службы без значка запуска доступны для анализа в Studio.
* «Источники» использует Android TV Input Framework. Для HDMI нужен опубликованный производителем вход и обработчик системного интента. При отсутствии этих возможностей используйте кнопку Source штатного пульта. Возможность переключения каналов определяется прошивкой.
* В «Оформлении» выберите «Сделать домашним экраном» и подтвердите выбор средствами Android. Если прошивка разрешает смену HOME, Android запускает выбранный экран при старте. Отдельной фоновой службы автозапуска нет.

Сначала запустите CatTV вручную и проверьте доступ к настройкам и входам ТВ. Оставьте заводской лаунчер включённым. Для возврата выберите его в системных настройках приложений по умолчанию, затем проверьте кнопку HOME. Только после этого удаляйте CatTV.

## Сборка

Снимки интерфейса с эмулятора доступны в разделах [оформления](PERSONALISATION.md) и [автонастройки](ASSISTANT.md).

Нужны JDK 17 или 21, Android SDK Platform 35 и Android Build Tools 35.0.0. Укажите SDK в `ANDROID_HOME` или `local.properties`. На Windows используйте путь без кириллицы для каталога сборки, поскольку загрузчик тестов Gradle может не найти классы в пути с кириллицей. Используйте `gradlew.bat` вместо `bash gradlew`.

```sh
cd launcher
bash gradlew testDebugUnitTest lintDebug assembleRelease assembleDebug
```

Первая сборка загружает зависимости. Вариант отладки подписан локальным тестовым ключом. Файл выпуска `app/build/outputs/apk/release/app-release-unsigned.apk` необходимо подписать перед установкой. Для явного выбора другой установленной версии Build Tools предусмотрен параметр Gradle `-PbuildToolsOverride=37.0.0`.

### Подпись на Windows

Из директории `launcher` при первом создании собственного ключа выполните `.\Sign-Local.ps1 -CreateKey`. Для следующих выпусков используйте `.\Sign-Local.ps1`. При необходимости передайте пути `-Apk`, `-Output`, `-Sdk`. Скрипт проверяет результат через apksigner и по умолчанию пишет `../out/CleanTV-Launcher.apk`.

Ключ PKCS#12 хранится в `%LOCALAPPDATA%\CleanTV\Signing\launcher.p12`. Пароль защищён Windows DPAPI для текущей учётной записи в `launcher.dpapi`. При смене ПК одной копии этих двух файлов может оказаться недостаточно. Подготовьте защищённую резервную копию ключа и пароля до переустановки Windows. Не публикуйте их и не переносите в репозиторий. Для обновления установленного APK потребуется прежний ключ подписи. APK из сборки отладки не обновляет подписанный выпуск.

### Установка и проверка

```sh
adb devices -l
adb -s SERIAL install -r ../out/CatTV-0.3.6/CatTV-0.3.6.apk
adb -s SERIAL shell am start -W -n org.cleantv.launcher/.MainActivity
```

Замените `SERIAL` идентификатором выбранного устройства. Приложение запрашивает `ACCESS_NETWORK_STATE` для индикатора сети и `INTERNET` для локального ADB. Нет рекламы, аналитики, встроенного браузера или облачной синхронизации. Плитки переиспользуются GridView, кэш баннеров и значков ограничен 3 МиБ. Обои декодируются с уменьшением и сохраняются в приватной папке. Обновление времени выполняет TextClock.

Подробности проверки приведены в [TESTING.md](TESTING.md).

## English

CatTV is the new name of CleanTV Launcher, a native Android HOME and Leanback activity for API 23+. The package ID `org.cleantv.launcher`, activity and release signing key are unchanged. Install the update over the previous release to keep your settings.

CatTV starts with the warm **Beige** theme and **Caramel** accent. The first update switches the untouched default to this combination and keeps custom colour choices. To restore the previous look, open [Personalise → Theme and wallpaper](PERSONALISATION.md), set **Theme** to **Dark** and **Accent** to **Mint**.

Keep the factory launcher enabled. Start CatTV once, check system settings and inputs, then choose **Personalise → Set as home screen** where Android permits this. Select the original HOME before uninstalling. A TV can restrict HOME selection, local file pickers and TV inputs independently.

Use Up from the first row to reach the tabs. Press OK to launch, long-press OK or Menu for favourites, moving, hiding or app info. Use arrows to reorder, OK to save, Back to cancel. Personalise controls the number of columns, tile height, theme, accent, local wallpaper, animations and hidden apps. The list includes launchable apps for the current Android user. The launcher prefers Leanback activities and banners. TV inputs appear when the firmware exposes compatible Android TV Input Framework services and handlers.

Build with JDK 17 or 21, Android SDK platform 35 and Build Tools 35.0.0 using the Gradle wrapper commands above. On Windows choose an ASCII build path. A release must be signed with your own persistent key. The optional Windows helper `Sign-Local.ps1 -CreateKey` creates a local PKCS#12 key once. Use `Sign-Local.ps1` for updates. Back up the key and password securely before changing systems. Windows DPAPI ties the encrypted password to the local account. Never publish signing files. Debug and release signatures differ.

CatTV includes [TV controls](CONTROLS.md) and [network isolation](PRIVACY.md). It uses ACCESS_NETWORK_STATE for the indicator, INTERNET for the [local ADB assistant](ASSISTANT.md) and the two foreground-service permissions for an active, owner-approved VPN. App artwork uses a bounded cache and recycled native views. [Testing notes](TESTING.md) cover the emulator and the physical validation still needed.

## Сторонние компоненты / Third-party components

[Зависимости и лицензии / Dependencies and licenses](DEPENDENCIES.md)

Gradle Wrapper 8.14.3 is provided under Apache License 2.0. The Kotlin 2.2.0 standard library (JetBrains and Kotlin contributors) uses Apache License 2.0. JUnit 4.13.2 is a test dependency, distributed under EPL 1.0. See the [license text and distribution details](gradle/LICENSE) and [Gradle notice](gradle/NOTICE). The Gradle distribution itself is fetched by the wrapper and verified against the pinned checksum.
