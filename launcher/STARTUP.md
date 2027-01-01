# CatTV 0.3.6 · Кнопка «Домой» и запуск на Xiaomi MiTV-MSSP3

Android TV 11 · `RTT2.211214.001.1065` · [English](#english)

**Быстрая настройка на ТВ.** Подключите [локальный ADB](ASSISTANT.md#локальный-доступ-adb) и выберите **Автонастройка → Запуск и ADB → Настроить через ADB**. CatTV прочитает настройки. Просмотрите [план](ASSISTANT.md#настроить-через-adb), оставьте нужные действия и нажмите **Применить**. Отладку и системные разрешения включаете вы.

Для прямого запуска CatTV должен распознать и сохранить прежний домашний экран. Если Android 11 оставляет распознанное штатное меню, попробуйте **Быстрый возврат через ADB**. Для этого нужны локальный ADB и один из двух вариантов возврата — активная служба или доступ «Поверх других приложений». Если доступа поверх окон нет, в плане может появиться **Запуск через ADB** для полной загрузки ТВ. После применения проверьте кнопку на пульте и полную перезагрузку по отдельности.

Если после выхода из приложения появляется экран с рядами рекомендаций, он похож на [Android TV Home][androidhome]. По внешнему виду нельзя установить, какой лаунчер выбрал Android. Проверьте это **на самом телевизоре**. Установщик на телефоне только устанавливает или обновляет CatTV.

## 1. Узнайте, что открывает «Домой»

1. В CatTV откройте **Автонастройка → Запуск и ADB**. Посмотрите, какой домашний экран указан. Для проверки имени пакета откройте **[Автонастройка → Диагностика](DIAGNOSTICS.md) → Основной HOME**. У Android TV Home это `com.google.android.tvlauncher`, у CatTV — `org.cleantv.launcher`. Запись журнала не нужна.
2. На вкладке **Запуск и ADB** выберите **Проверить «Домой»**. Кнопка отправляет стандартный [запрос HOME][home]. Она не меняет настройки.
3. Откройте другое приложение и коротко нажмите кнопку с домиком на пульте. На [некоторых пультах Xiaomi][remote] есть отдельная кнопка **Mi / PatchWall**. Если результат отличается от проверки в CatTV, учитывайте, что прошивка может назначать физическим кнопкам свои действия.

**«Назад»** на главном экране CatTV оставляет вас в лаунчере. Пока CatTV не назначен основным экраном, для выхода используйте **Оформление → Выйти из CatTV**.

## 2. Назначьте CatTV основным экраном

Если обе проверки уже открывают CatTV и **Основной HOME** показывает `org.cleantv.launcher`, менять назначение не нужно. Если другой экран появляется только после перезагрузки, перейдите к разделу 4.

1. На MiTV-MSSP3 в профиле владельца настройте [локальный ADB](ASSISTANT.md#локальный-доступ-adb). Откройте **Автонастройка → Запуск и ADB → Проверить ADB**, выберите **Закрепить CatTV через ADB** и подтвердите действие. Оставьте заводской лаунчер включённым.
2. CatTV проверит доступные домашние экраны, сохранит прежний HOME и запросит смену. Затем сверит, какой экран реально выбрал Android, и проверит роль HOME, когда система сообщает её статус. Если прежний экран нельзя определить однозначно или данные расходятся, приложение пропустит смену.
3. Проверьте **Диагностика → Основной HOME**, повторите обе проверки из раздела 1 и перезагрузите телевизор. Снова проверьте кнопку. Выключите отладку, если функции ADB больше не нужны. Даже при подтверждённом назначении прошивка может открыть свой экран при включении или отдельно обработать нажатие.

Если ADB недоступен, кнопки закрепления нет или смена не подтверждена, попробуйте **Автонастройка → Запуск и ADB → Выбрать домашний экран**. Выберите CatTV в Android и подтвердите постоянный выбор, если система его предлагает. Повторите проверки.

Если окно выбора сразу закрывается, проверьте «Основной HOME» ещё раз. В Android TV 11 [настройки ТВ][tvstub] могут принять запрос и [сразу завершиться][stubcode]. Системный [контроллер разрешений][homepicker] тоже может закрыть окно, если производитель [скрыл выбор HOME][hiddenrole]. Сам факт запуска команды не подтверждает смену экрана.

## 3. Если Android сохраняет штатный HOME

### Быстрый возврат через ADB на Android 11

Сначала проверьте прямое назначение из раздела 2. Если штатный экран всё равно появляется, настройте один из двух резервных режимов ниже. Если вы уже включили возврат в CatTV 0.3.3, второй раз настраивать его не нужно.

1. Откройте **Автонастройка → Запуск и ADB → Быстрый возврат через ADB**. Подтвердите проверку подключения на ТВ. Пункт появляется при действующем резервном режиме на Android 11.
2. Откройте приложение, нажмите домик на пульте. При получении сигнала CatTV через локальный ADB проверяет, на переднем ли плане согласованный штатный экран. Для него запрашивается однократное открытие CatTV. Штатное меню может мелькнуть. Нет фонового опроса или хранения списка окон.
3. Ускорение требует доступного локального ADB. Отладка даёт широкие права, используйте её только в доверенной сети. Для обычного возврата выключите ускорение повторным выбором того же пункта и отключите отладку, если она больше не нужна. Изменение порта сбрасывает согласие. После разового прямого назначения HOME постоянная отладка не нужна.

В **Диагностике** сопоставьте «Основной HOME», «Системный HOME при загрузке» и роль CatTV. Вторая строка показывает, как Android сейчас разрешает запрос без категории DEFAULT. Фактический результат проверьте полной перезагрузкой.

![Выбор и проверка HOME на эмуляторе с Quickstep](../docs/images/cattv-home-setup.png)

Поддерживаются системные Android TV Home, Google TV Home и AOSP Launcher3. CatTV сверяет системный статус пакета и конкретный компонент HOME. Для Launcher3 также обязательно совпадение с текущим HOME. Если кандидат не определён однозначно, предложение включить режим не появится.

Выберите **один** резервный режим. Оба сохраняют системное назначение HOME. Если вам достаточно нажатия кнопки на пульте, попробуйте первый способ. Если вы хотите возвращаться и при открытии штатного экрана после выхода из приложения, используйте второй способ. Перед сменой режима выключите предыдущий.

### Кнопка «Домой» без спец. возможностей

Если возможно, сначала закрепите CatTV через ADB. При резервном возврате штатное меню может оставаться на экране несколько секунд. На эмуляторе Android 11 между открытием Quickstep и CatTV прошло около пяти секунд. На этом эмуляторе прямое назначение HOME устранило промежуточный экран. Эти пять секунд относятся к возврату по кнопке. Запуск после полной перезагрузки настраивается отдельно в разделе 4.

Режим доступен на Android 6–13 для распознанного штатного лаунчера. Начиная с [Android 14](https://developer.android.com/develop/background-work/background-tasks/broadcasts#android-14), система может отложить сигнал до следующего открытия CatTV. Поэтому на новых версиях используйте выбор HOME или службу возврата.

1. Выключите **Возврат в CatTV**, если служба активна. Откройте **Автонастройка → Запуск и ADB → Кнопка «Домой» без спец. возможностей**. Проверьте указанный штатный экран.
2. На Android 10 и новее выберите CatTV в разделе [«Поверх других приложений»][overlay] и предоставьте доступ, если согласны. Это широкое разрешение для запуска из фона. CatTV не рисует поверх окон. Если пункт отсутствует, этот способ недоступен.
3. Вернитесь в CatTV и **подтвердите включение**. Если диалог не появился, снова откройте тот же пункт. Одного разрешения недостаточно.
4. Запустите из CatTV другое приложение и коротко нажмите **кнопку с домиком на пульте**. Штатный экран может на мгновение появиться перед CatTV.

В Android 11 при обработке [кнопки HOME][homekey] система может отправить [сигнал `ACTION_CLOSE_SYSTEM_DIALOGS`][broadcast] с причиной `homekey`. CatTV ожидает этот сигнал без фоновой службы, пока его процесс находится в памяти. Если Android выгрузил процесс, снова откройте CatTV вручную. Режим зависит от прошивки. Для теста нужен физический «Домой» или событие `KEYCODE_HOME`. **Проверить «Домой»** отправляет обычный запрос HOME. Он и кнопка «Назад» в другом приложении этот режим не запускают.

**Как проверить сигнал.** В [диагностике](DIAGNOSTICS.md) нажмите **Включить запись**, повторите шаг 4, вернитесь в CatTV и нажмите **Обновить**. Событие «Получен системный сигнал кнопки „Домой“» подтверждает получение сигнала. «Запрошен запуск CatTV по кнопке „Домой“» означает, что приложение попросило Android открыть экран. Проверьте результат на ТВ, поскольку прошивка может [ограничить запуск из фона][limits]. Если первого события нет, откройте CatTV и повторите тест. Возможно, прошивка не отправляет этот сигнал. После проверки остановите запись.

### Возврат в CatTV через специальные возможности

Доступно с Android 7. Сначала выключите режим «Кнопка „Домой“ без спец. возможностей».

1. В **Автонастройка → Запуск и ADB → Возврат в CatTV** проверьте, для какого штатного экрана предлагается возврат. Режим доступен, только если CatTV определил ровно один подходящий системный HOME. Он не срабатывает на запуск PatchWall или Xiaomi TV+.
2. Подтвердите свой выбор и вручную разрешите одноимённую службу. Если прямой переход не сработал, выберите **Открыть настройки ТВ**. Ваш выбор в CatTV сохраняется. На ТВ откройте **Настройки → Настройки устройства → Специальные возможности → Возврат в CatTV** и подтвердите включение. В [Android TV 11][tvaccess] этот раздел может быть встроен в меню без отдельного окна для прямого запуска. [Названия разделов][accessmenu] зависят от прошивки. Если служба недоступна, пропустите этот способ.
3. Снова откройте приложение и нажмите «Домой». Штатный экран может ненадолго появиться. В диагностике он по-прежнему может числиться основным.

Служба реагирует на событие открытия конкретного проверенного штатного HOME и запрашивает запуск CatTV. Она не читает содержимое окон и не перехватывает нажатия. Режим не отключает приложения, не требует ADB и не назначает новый HOME. Чтобы оставить штатный экран открытым, сначала отключите **Возврат в CatTV** в том же меню. Разрешение службы можно отозвать в **Специальных возможностях** ТВ.

## 4. Если другой экран появляется только при включении

Проверьте **перезагрузку** через меню питания отдельно от [выхода из сна][power]. После сна телевизор может вернуть последнее приложение или вход HDMI. Если «Домой» уже открывает CatTV, проверьте, что именно запускается при включении.

| Экран | Что проверить |
| --- | --- |
| [Android TV Home][androidhome] | Сверьте «Основной HOME» с результатом проверки кнопки и настройте выбор по разделам 1–3. |
| [PatchWall][patch] | Это интерфейс Xiaomi. На некоторых моделях есть **Настройки → Настройки устройства → PatchWall → Set PatchWall as default launcher**. Если этот переключатель доступен и включён, выключите его и перезагрузите ТВ. |
| [Xiaomi TV+][tvru] | Это видеосервис. Проверьте его параметры автозапуска и выбранный источник при включении ТВ, если они доступны. |

**Запуск при полной загрузке.** Включите **Автонастройка → Запуск и ADB → Запуск после включения ТВ**. На Android 10 и новее разрешите [особый доступ «Поверх других приложений»][overlay] и вернитесь для подтверждения. CatTV не рисует поверх окон. Приложение может переключить экран с текущего приложения или входа.

CatTV однократно запрашивает запуск сразу при получении [`BOOT_COMPLETED`][boot], если экран активен и разблокирован. Сигнал приходит после загрузки Android. Его время зависит от прошивки, а [Android может ограничивать фоновый запуск][limits]. Этот режим не срабатывает после сна и не требует службы возврата.

**Запуск через ADB.** Если на Android 11 нет доступа поверх окон и CatTV распознал штатный HOME, в **Запуск и ADB → Настроить через ADB** можно выбрать этот вариант. После полной загрузки CatTV однократно проверяет активный экран и запрашивает запуск только поверх распознанного штатного HOME. Если открыто другое приложение, CatTV не переключает его.

Для этого режима и [проверки отключённых пакетов](BACKGROUND.md#проверка-при-загрузке) нужен доступный, заранее авторизованный локальный ADB. Оба режима сбрасываются при смене порта и не требуют постоянной службы. Обычный HOME и запуск с разрешением поверх окон не ждут ADB.

**Если запускается PatchWall или Xiaomi TV+.** На указанной сборке откройте [Автонастройка → Фоновые приложения → Анализ процессов](BACKGROUND.md). Если не пользуетесь этими приложениями, можно выбрать отдельную строку **ADB** или **Отключить PatchWall и Xiaomi TV+**. Меню PatchWall и кнопка Mi могут перестать работать, потоковые каналы и автозапуск Xiaomi TV+ станут недоступны. **Каналы PatchWall** отключаются отдельно и относятся к рядам каналов в штатном меню. После **Проверить и отключить** проверьте результат для каждого пакета. Эти действия не назначают HOME. Работа CatTV на физическом MiTV-MSSP3 с этой сборкой не проверена.

**Как отменить изменения.** Если отключали пакеты, в разделе **Фоновые приложения** выберите каждый сохранённый пакет и **Восстановить** через локальный ADB. Выключите включённые вами режимы возврата и запуска, отзовите их разрешения. Выберите прежний домашний экран в Android. Если закрепляли CatTV через ADB, можно подключить локальный ADB и выбрать **Вернуть прежний экран**. Проверьте «Домой» и выключите отладку. Оставьте заводской лаунчер включённым.

## English

**Quick setup on the TV.** Authorize [local ADB](ASSISTANT.md#english-summary) and open **Auto setup → Startup and ADB → Set up via ADB**. CatTV reads the current settings. Review the plan, select what to change and choose **Apply**. You control debugging and Android permissions.

Direct assignment requires a verified previous Home that CatTV can save for recovery. If Android 11 keeps the stock menu, quick return requires a recognized stock Home, local ADB and either the active return service or permission to display over other apps. Without overlay access, the plan may offer **Launch via ADB** for a full restart. Test the remote Home key and a full restart separately.

### 1. Identify the actual Home app

A screen with rows of recommendations may be [Android TV Home][androidhome]. Confirm the selection **on the TV**. The phone installer only installs or updates CatTV.

1. Open **Auto setup → Startup and ADB**. Check **[Auto setup → Diagnostics](DIAGNOSTICS.md) → Default HOME** for the package. Android TV Home uses `com.google.android.tvlauncher`. CatTV uses `org.cleantv.launcher`. Recording is optional.
2. Select **Test Home** under **Startup and ADB**. This sends a standard [HOME intent][home] without changing the selection.
3. Open another app and briefly press the house button on your remote. [Some Xiaomi remotes][remote] have a separate **Mi / PatchWall** key. Firmware may assign a different action to a physical button.

**Back** on the CatTV main screen keeps you in CatTV. If CatTV is not the default Home app, choose **Personalise → Exit CatTV** to leave.

### 2. Choose CatTV as Home

If both tests open CatTV and **Default HOME** shows `org.cleantv.launcher`, no reassignment is needed. If a different screen appears only on restart, go to section 4.

1. On MiTV-MSSP3, set up [local ADB](ASSISTANT.md#english-summary) in the owner profile. Open **Auto setup → Startup and ADB → Test ADB**. Select **Pin CatTV via ADB** and confirm. Keep the factory launcher enabled.
2. CatTV checks the available Home apps, saves the previous Home and requests the change. It verifies which Home Android actually resolves and checks the HOME role when available. It skips the change if the previous Home is ambiguous or the checks disagree.
3. Check **Diagnostics → Default HOME**, repeat both tests from section 1 and restart the TV. Test the button again. Turn debugging off if you no longer need ADB features. Even with a confirmed assignment, firmware can show its own screen at power-on or handle the physical key separately.

If ADB is unavailable, the pin option is missing or the change is unconfirmed, try **Auto setup → Startup and ADB → Choose Home app**. Choose CatTV and select Always if offered. Repeat the checks.

If the picker closes immediately, recheck Default HOME. Android TV 11 includes a [TV settings handler][tvstub] that can accept the request and [immediately finish][stubcode]. The [system permission controller][homepicker] can also close the picker if the manufacturer [hides Home selection][hiddenrole]. Opening the picker alone does not confirm a change.

### 3. If the stock Home stays selected

#### Quick return via ADB on Android 11

Try direct Home assignment first. If a stock screen still appears, enable one of the two fallback modes below. A working CatTV 0.3.3 setup carries over. Select **Auto setup → Startup and ADB → Quick return via ADB** and confirm the local connection. Open an app and press Home on the remote. On this event CatTV checks the current foreground activity via local ADB. Only the approved stock screen qualifies for a single accelerated launch. It may still flash briefly. No polling or activity history is stored.

Quick return requires debugging. Use only a trusted network. Select the option again to turn it off, then turn off debugging when no longer needed. Changing ports clears consent. Direct Home assignment works independently of this option. Diagnostics compares the ordinary Home route with the system request without DEFAULT and the CatTV role. Verify the actual screen after reboot.

CatTV checks the system package and its exact HOME component. It supports Android TV Home, Google TV Home and AOSP Launcher3. Launcher3 must also be the currently resolved HOME. The activation option is hidden if there is no unique supported candidate.

Choose **one** fallback. Both leave the default HOME unchanged. Use the first method for the remote’s Home key. Use the second if you also want to return when leaving an app opens the stock Home screen. Turn off the previous mode before switching.

#### Home without accessibility

Try assigning CatTV via ADB first. In fallback mode, stock Home may remain visible for several seconds. Our Android 11 emulator showed Quickstep for about five seconds before opening CatTV. Direct Home assignment removed this intermediate screen on that emulator. This delay was observed during Home key fallback. Full boot has a separate setting in section 4.

Available on Android 6–13 with a recognized stock launcher. Starting with [Android 14](https://developer.android.com/develop/background-work/background-tasks/broadcasts#android-14), Android can defer the signal until CatTV is opened again. Use Home assignment or the accessibility service on newer versions.

1. Turn off **Return to CatTV** if its service is active. Open **Auto setup → Startup and ADB → Home without accessibility**. Check the identified stock Home.
2. On Android 10 and later, choose CatTV under [Display over other apps][overlay] and grant access if you agree. This broad permission allows background launch requests. CatTV draws no overlay. Skip this method if the permission is unavailable.
3. Return to CatTV and **confirm activation**. If the prompt does not appear, open the same option again. The permission alone does not turn it on.
4. Launch another app from CatTV and briefly press the **house button on the remote**. The stock screen may briefly appear first.

On Android 11, handling the [Home key][homekey] can trigger an [`ACTION_CLOSE_SYSTEM_DIALOGS` broadcast][broadcast] with reason `homekey`. CatTV listens without a background service while its process remains in memory. If Android removes that process, open CatTV manually again. This requires firmware support and a physical Home press or `KEYCODE_HOME` event. **Test Home** sends a normal HOME intent. Neither that test nor pressing Back in another app triggers this mode.

**Check the signal.** Enable recording in [Diagnostics](DIAGNOSTICS.md), repeat step 4, return to CatTV and refresh the report. Look for the system Home signal followed by a CatTV launch request. Verify the actual screen on the TV because Android may [limit background launches][limits]. If the first event is missing, reopen CatTV and repeat the test. Your firmware may not send the signal. Stop recording afterwards.

#### Return to CatTV using accessibility

Requires Android 7 or later. Turn off **Home without accessibility** first.

1. Open **Auto setup → Startup and ADB → Return to CatTV**. Check the stock Home identified by CatTV. This option requires exactly one eligible system Home activity. Opening PatchWall or Xiaomi TV+ does not trigger it.
2. Confirm your choice and enable the service manually. If the direct shortcut fails, choose **Open TV settings**. CatTV retains your choice. On the TV, open **Settings → Device Preferences → Accessibility → Return to CatTV** and enable it. [Android TV 11][tvaccess] can embed this page in the settings menu without a direct entry point. [Menu labels][accessmenu] vary by firmware. Skip this method if the service is unavailable.
3. Open another app and press Home. The stock screen may briefly appear. Diagnostics can still list it as the default.

The service responds to the opening event for the specific verified stock Home by requesting CatTV. It does not read window contents, intercept keys, disable packages or change the default Home. It works independently of ADB. To use the stock screen again, turn **Return to CatTV** off in the same menu and revoke the service permission in the TV’s **Accessibility** settings.

### 4. If another screen appears only at startup

Choose **Restart** in the power menu. Test [wake from sleep][power] separately, as it can resume the last app or HDMI input. If Home already opens CatTV, identify the startup screen.

| Screen | What to check |
| --- | --- |
| [Android TV Home][androidhome] | Compare Default HOME with the two Home tests and follow sections 1–3. |
| [PatchWall][patch] | This is Xiaomi’s interface. On supported models turn off **Settings → Device Preferences → PatchWall → Set PatchWall as default launcher** and restart. |
| [Xiaomi TV+][tven] | This is a streaming service. Check its auto-start options and the TV’s power-on input settings if available. |

**Full boot.** Enable **Auto setup → Startup and ADB → Launch after TV startup**. On Android 10 and later grant [Display over other apps][overlay] and return to confirm. CatTV draws no overlay. It may switch away from the current app or input.

CatTV requests a launch once as soon as it receives [`BOOT_COMPLETED`][boot] if the display is interactive and unlocked. Android sends this signal after boot. Delivery depends on the firmware and [Android may restrict background launches][limits]. This option does not run on wake or require the return service.

**Launch via ADB.** If overlay access is missing on Android 11 and CatTV recognizes the stock Home, select this option in **Startup and ADB → Set up via ADB**. After boot CatTV checks the foreground activity once and requests a launch only if that stock Home is visible. Other apps stay in front.

This option and [startup package checks](BACKGROUND.md#startup-checks) require previously authorized local ADB to be available. Changing the port resets both options. Neither runs a persistent service. Normal Home and the standard fallback with overlay permission start independently of ADB.

**If PatchWall or Xiaomi TV+ starts.** On the build listed above, open [Auto setup → Background apps → Process analysis](BACKGROUND.md#english). If you do not use these apps, choose a single **ADB** row or **Disable PatchWall and Xiaomi TV+**. The PatchWall menu and Mi key may stop working, and Xiaomi TV+ streaming channels and auto-start will become unavailable. **PatchWall channels** is a separate choice for stock Home rows. Confirm **Check and disable** and review each package result. These changes leave HOME unchanged. CatTV has not been tested on a physical MiTV-MSSP3 with this firmware.

**To undo changes**, first reconnect local ADB if you disabled packages. Select each saved package in **Background apps** and choose **Restore**. Switch off the optional return and boot settings you enabled and revoke their permissions. Select the previous Home in Android. If you pinned CatTV via ADB, you can reconnect local ADB and choose **Restore previous Home**. Test Home and turn debugging off. Keep the factory launcher enabled.

[androidhome]: https://play.google.com/store/apps/details?id=com.google.android.tvlauncher
[home]: https://developer.android.com/reference/android/content/Intent#CATEGORY_HOME
[tvstub]: https://android.googlesource.com/platform/packages/apps/TvSettings/+/refs/tags/android-11.0.0_r1/Settings/AndroidManifest.xml#733
[stubcode]: https://android.googlesource.com/platform/packages/apps/TvSettings/+/refs/tags/android-11.0.0_r1/Settings/src/com/android/tv/settings/EmptyStubActivity.java#23
[homepicker]: https://android.googlesource.com/platform/packages/apps/PackageInstaller/+/refs/tags/android-11.0.0_r1/AndroidManifest.xml#208
[hiddenrole]: https://android.googlesource.com/platform/packages/apps/PackageInstaller/+/refs/tags/android-11.0.0_r1/src/com/android/permissioncontroller/role/ui/DefaultAppActivity.java#89
[tvaccess]: https://android.googlesource.com/platform/packages/apps/TvSettings/+/refs/tags/android-11.0.0_r1/Settings/res/xml/device.xml#95
[accessmenu]: https://support.google.com/androidtv/answer/6123320
[homekey]: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android11-release/services/core/java/com/android/server/policy/PhoneWindowManager.java#5135
[broadcast]: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android11-release/services/core/java/com/android/server/am/ActivityManagerService.java#19611
[remote]: https://i01.appmifile.com/webfile/globalimg/Global_UG/Mi_Ecosystem/Mi_TV_4A_100_cm_40/en_V1.pdf#page=4
[power]: https://www.mi.com/global/support/faq/details/KA-06633/
[patch]: https://gadgetstouse.com/blog/2021/09/28/remove-patchwall-as-default-launcher-on-mi-tv/
[tvru]: https://www.mi.com/kz-ru/support/article/KA-201027/
[tven]: https://www.mi.com/in/product/xiaomi-smart-tv-a-series-2024/faq/
[overlay]: https://developer.android.com/reference/android/Manifest.permission#SYSTEM_ALERT_WINDOW
[boot]: https://developer.android.com/reference/android/content/Intent#ACTION_BOOT_COMPLETED
[limits]: https://developer.android.com/guide/components/activities/secure-bal
