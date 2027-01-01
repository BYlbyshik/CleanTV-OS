# Фоновые приложения CatTV · Background apps

CatTV 0.3.6 · Xiaomi MiTV-MSSP3 · Android TV 11 · `RTT2.211214.001.1065` · [English](#english)

## Анализ процессов

Подключите [локальный ADB](ASSISTANT.md) и откройте **Автонастройка → Фоновые приложения → Анализ процессов**. Снимок показывает запущенные пользовательские приложения. Для указанной сборки CatTV также сверяет установленные пакеты со списком ниже. Наличие пакета само по себе не подтверждает фоновую активность или передачу данных.

**RSS** — примерный объём оперативной памяти, занятой процессом. [Общие страницы памяти][rss] могут учитываться несколько раз. Сумма значений не показывает, сколько памяти освободится.

## Как отключить отдельные компоненты

[CleanYourTV][clean] и основанный на его списке [TidyTV][tidy] указывают для MiTV-MSSP3 сборку `RTT2.211214.001.1065`. **CatTV на физическом телевизоре этой модели не тестировали.** Оставьте заводской Android TV Home включённым. Если нужно изменить действие кнопки «Домой», сначала [назначьте CatTV основным экраном](STARTUP.md). Отключение пакетов не меняет HOME.

В **Автонастройка → Запуск и ADB → Настроить через ADB** можно выбрать по отдельности PatchWall, Xiaomi TV+, рекомендации Android TV, аналитику Xiaomi, Xiaomi Statistic и Google Feedback. До применения проверьте список. На других моделях и сборках план не меняет системные пакеты.

В **Анализе процессов** выберите строку **ADB** для одного пакета или одну из двух пар. Пара появляется, когда в списке есть оба компонента и ни у одного нет сохранённой записи. Проверьте перечень и риски, затем подтвердите **Проверить и отключить**. Строки с ⓘ открывают сведения о приложении.

| Действие | Возможные последствия |
| --- | --- |
| **Отключить PatchWall и Xiaomi TV+** | Меню PatchWall и кнопка Mi на пульте могут перестать работать. Станут недоступны потоковые каналы и автозапуск Xiaomi TV+. Можно выбрать только PatchWall или только Xiaomi TV+ в отдельной строке. |
| **Каналы PatchWall** | Отдельный выбор. Из штатного меню могут исчезнуть ряды каналов PatchWall. В пару выше этот пакет не входит. |
| **Отключить рекомендации и аналитику** | Из Android TV Home могут исчезнуть подборки и каналы. Может прекратиться отправка статистики компонентом Xiaomi. Другие службы всё ещё могут передавать данные. |
| **Xiaomi Statistic** | Отключает отдельный компонент статистики Xiaomi. Другие службы могут продолжать передачу данных. |
| **Google Feedback** | Может пропасть форма отправки отзывов и отчётов об ошибках Google. |

**Что проверяет CatTV.** Для каждого пакета [SystemQuiet](app/src/main/java/org/cleantv/launcher/SystemQuiet.kt) сверяет профиль владельца (пользователь 0), модель, Android 11 (API 30), сборку, системный статус пакета, версию, уникальный UID и состояние. Защищены домашние экраны, системные службы с постоянными процессами, клавиатуры, VPN, администраторы устройства и службы специальных возможностей.

Для PatchWall, Xiaomi TV+ и каналов PatchWall перед отключением дополнительно нужны доступный Android TV Home и однозначно выбранный HOME — CatTV или Android TV Home. CatTV проверяет список служб ТВ-входов, включая отключённые. Если в нём есть выбранный пакет или обязательные сведения недоступны, CatTV пропустит изменение.

**Как проверить результат.** CatTV сохраняет исходное состояние локально, повторяет проверку перед [`pm disable-user --user 0`][kill] и сверяет ответ и новое состояние в Android. У каждого пакета свой результат. В паре может отключиться только один. Данные и приложения сохраняются. Повторных остановок по таймеру нет. Проверьте кнопку «Домой», пульт, эфирные каналы и HDMI, затем перезагрузите ТВ и повторите проверку. Экономия памяти не гарантирована.

**Откат.** Откройте **Автонастройка → Фоновые приложения**. Под анализом процессов выберите сохранённый пакет и **Восстановить**. Для восстановления нужен локальный ADB. По подтверждённой записи CatTV вернёт исходное состояние «по умолчанию» или «включено». Если осталась только предварительная запись, изменилась версия или не удаётся сверить состояние, автоматическое включение блокируется. Проверьте **Настройки Android → Приложения → Все приложения → Показать системные → приложение → Включить**. Восстановите нужные пакеты до удаления CatTV или очистки его данных. Выключайте отладку, когда функции ADB больше не нужны.

## Проверка при загрузке

В [плане настройки](ASSISTANT.md#настроить-через-adb) можно отметить **Проверять отключённые при старте**. Проверьте названия приложений перед подтверждением. CatTV запоминает только успешно отключённые в этом плане пакеты и прежние отключения с подтверждённой записью CatTV. В список могут попасть и **Каналы PatchWall** (`com.mitv.tvhome.michannel`), если вы уже отключили их через CatTV.

После полной загрузки ТВ CatTV проверяет список один раз. Если заранее авторизованный локальный ADB недоступен, предусмотрена одна повторная попытка. Постоянной службы нет. **Пакет из списка может отключиться снова, даже если вы включили его вручную в Android.**

Чтобы прекратить проверку всего списка, выключите **Автонастройка → Запуск и ADB → Проверять отключённые при старте**. Это сохраняет текущее состояние пакетов. Чтобы исключить и вернуть один пакет, выберите его в **Фоновые приложения** и нажмите **Восстановить**. Смена порта ADB сбрасывает проверку и запуск через ADB.

## Пакеты на этой сборке · Packages on this build

| Пакет / Package | Что может измениться / What may be affected |
| --- | --- |
| `com.miui.tv.analytics` | Аналитика MIUI TV / MIUI TV analytics |
| `com.xiaomi.statistic` | Статистика Xiaomi / Xiaomi statistics |
| `com.google.android.feedback` | Отправка отзывов и отчётов Google / Google feedback and reports |
| `com.mitv.tvhome.atv` | Меню PatchWall и кнопка Mi / PatchWall menu and Mi key |
| `com.mitv.tvhome.michannel` | Каналы PatchWall на домашнем экране / PatchWall channel rows |
| `com.google.android.tvrecommendations` | Рекомендации Android TV / Android TV recommendations |
| `com.mitv.tvhome.mitvplus` | Каналы Xiaomi TV+ / Xiaomi TV+ streaming |
| `com.xiaomi.mimusic2` | Музыка Xiaomi / Xiaomi Music |
| `com.mitv.gallery` | Просмотр фотографий / Mi Gallery |
| `com.google.android.play.games` | Игровые функции Google Play / Google Play Games |
| `com.google.android.youtube.tvmusic` | Музыка YouTube / YouTube Music |
| `com.google.android.videos` | Google TV / Play Movies & TV |

Оставьте включёнными штатный домашний экран, Chromecast, обновления прошивки, ТВ-тюнер, HDMI и службы пульта. Если не уверены в назначении приложения, сохраните его исходное состояние.

## Автоматическая проверка

Выберите до восьми обычных пользовательских приложений. Проверьте результат вручную, затем при желании включите проверку при возврате домой. Режим **только при нехватке памяти** пропускает автоматическую проверку, пока сам Android не сообщит о нехватке ОЗУ через [`ActivityManager.MemoryInfo.lowMemory`][low]. Для автоматических проверок нужен доступ к ADB.

Перед действием CatTV повторно проверяет выбор владельца, текущий экран, процессы и защищённые службы. При недостатке данных приложение пропускается. Для подходящих приложений CatTV запрашивает [`am kill`][kill] и проверяет, исчезли ли процессы. Android решает, какие фоновые процессы можно завершить. Принудительная остановка (`force-stop`), удаление и очистка данных не применяются.

Приложение может запуститься снова или дольше открываться. Для отмены уберите его из списка и откройте заново. Если автоматизация больше не нужна, выключите её и отключите отладку.

## English

Connect [local ADB](ASSISTANT.md#english-summary) and open **Auto setup → Background apps → Process analysis**. The snapshot shows running user apps. On the exact build above, CatTV also checks installed packages against the table. A package match alone cannot establish activity or data transmission. **RSS** estimates resident memory and includes [shared pages][rss]. Adding the figures can count pages twice and overstate possible savings.

### Disable selected components

[CleanYourTV][clean] and [TidyTV][tidy], which uses its list, identify build `RTT2.211214.001.1065` on MiTV-MSSP3. **CatTV has not been tested on this physical TV model.** Keep Android TV Home enabled. To change the Home button, [assign CatTV as Home](STARTUP.md#english) first. Disabling packages leaves HOME unchanged.

Under **Auto setup → Startup and ADB → Set up via ADB**, you can select PatchWall, Xiaomi TV+, Android TV recommendations, Xiaomi analytics, Xiaomi Statistic and Google Feedback individually. Review the list before applying. Other models and builds retain their system package settings.

Under **Process analysis**, choose a single **ADB** row or a pair. A pair appears when both entries are listed and neither has a saved record. Review the affected packages and risks, then confirm **Check and disable**. Rows marked ⓘ open app information.

| Action | Possible effects |
| --- | --- |
| **Disable PatchWall and Xiaomi TV+** | The PatchWall menu and Mi key may stop working. Xiaomi TV+ streaming channels and auto-start will be unavailable. Each app also has its own row. |
| **PatchWall channels** | This separate choice can remove PatchWall channel rows from stock Home. The pair above leaves it untouched. |
| **Disable recommendations and analytics** | Some Android TV Home rows may disappear. The Xiaomi analytics component may stop reporting. Other services can still send data. |
| **Xiaomi Statistic** | Disables a separate Xiaomi statistics component. Other services may still send data. |
| **Google Feedback** | The form for sending feedback and error reports to Google may disappear. |

[SystemQuiet](app/src/main/java/org/cleantv/launcher/SystemQuiet.kt) verifies owner user 0, model, Android 11 (API 30), build, system package status, version, unique UID and state. It protects Home apps, persistent system apps, keyboards, VPNs, device administrators and accessibility services.

Disabling PatchWall, Xiaomi TV+ or PatchWall channels also requires an available Android TV Home and a single resolved Home of CatTV or Android TV Home. CatTV checks TV input services, including disabled ones. It skips a package if it supplies an input service or required information is missing.

CatTV saves the original state locally, rechecks it before [`pm disable-user --user 0`][kill] and verifies the response and resulting state. Check each outcome. Only one app in a pair may have changed. No apps or data are deleted and no recurring stop is scheduled. Test Home, remote keys, live TV and HDMI, then restart and repeat the tests. Memory savings are not guaranteed.

**Undo.** With local ADB connected, open **Auto setup → Background apps**. Select each saved package below Process analysis and choose **Restore**. CatTV can restore the original default or enabled state only with a confirmed matching record. If the record is preliminary, the version changed or Android cannot confirm the state, check **Android Settings → Apps → See all apps → Show system apps → the app → Enable**. Restore packages before uninstalling CatTV or clearing its data. Turn off debugging when you no longer need ADB features.

### Startup checks

Select **Check disabled apps at startup** in the [setup plan](ASSISTANT.md#english-summary). Review the app names before confirming. The list includes only apps that CatTV successfully disabled in this plan or has a confirmed record of disabling earlier. **PatchWall channels** (`com.mitv.tvhome.michannel`) can appear here if you previously disabled them through CatTV.

After a full restart CatTV checks the list once, with one retry if previously authorized local ADB is unavailable. No persistent service runs. **CatTV may disable a listed package again even if you enabled it manually in Android.**

To stop all checks, turn off **Auto setup → Startup and ADB → Check disabled apps at startup**. Package states remain as they are. To remove an individual app from the list and restore it, select the saved package in **Background apps** and choose **Restore**. Changing the ADB port resets startup checks and Launch via ADB.

Keep stock Home, Chromecast, OTA updates, tuner, HDMI and remote services enabled. Leave unfamiliar apps unchanged.

### Automatic checks

Select up to eight ordinary user apps and test manually before enabling AutoCare on return to Home. The optional **low memory only** mode skips automatic checks unless Android sets [`ActivityManager.MemoryInfo.lowMemory`][low]. AutoCare needs ADB access.

AutoCare rechecks your selection, the foreground screen, processes and protected services. It skips uncertain cases, requests [`am kill`][kill] only for eligible selected user apps and checks whether processes disappeared. Android decides which background processes can exit. AutoCare never disables, force-stops or uninstalls packages or clears app data.

Apps may restart or take longer to reopen. Remove an app from your selection and reopen it to resume use. Turn off AutoCare and debugging when no longer needed.

[tidy]: https://tidytv.winkle.dev/tv/xiaomi-mitv-mssp3/
[clean]: https://cleanyourtv.site/tv/xiaomi-mitv-mssp3/
[rss]: https://developer.android.com/topic/performance/memory-management
[low]: https://developer.android.com/reference/android/app/ActivityManager.MemoryInfo#lowMemory
[kill]: https://developer.android.com/tools/adb
