# Запуск CatTV на Xiaomi MiTV-MSSP3 · Android 11

[`CatTV-0.3.1.apk`](https://github.com/BYlbyshik/CleanTV-OS/releases/tag/launcher-v0.3.1) · [English](#english)

**«Назад»** на главном экране CatTV теперь оставляет вас в лаунчере, даже если вы открыли его как приложение. Для выхода, пока CatTV не назначен домашним экраном, выберите **Оформление → Выйти из CatTV**.

## 1. Проверьте кнопку «Домой»

В CatTV откройте **Автонастройка → Запуск и ADB → Выбрать домашний экран**. Выберите CatTV в Android. Откройте другое приложение и коротко нажмите **Android TV Home**. На [некоторых пультах Xiaomi][remote] есть отдельная кнопка **Mi / PatchWall**. CatTV её не перехватывает.

Если «Домой» открывает штатный экран, в профиле владельца настройте [локальный ADB](ASSISTANT.md) и выберите **Закрепить CatTV через ADB** на той же вкладке. CatTV проверит и сохранит прежний домашний экран, затем проверит результат. Если Android показывает окно выбора вместо конкретного лаунчера, изменение пропускается. Приложения остаются включёнными. Проверьте «Домой» ещё раз и выключите отладку.

## 2. Если первым открывается Xiaomi

**Перезагрузите** телевизор через меню питания. [Короткое нажатие питания][power] может перевести ТВ в сон. При пробуждении может вернуться последнее приложение или вход HDMI.

Если «Домой» открывает CatTV, а при загрузке появляется Xiaomi, уточните название через **Настройки Android → Приложения** или удерживайте OK на плитке в CatTV и выберите **О приложении**.

* **PatchWall** — интерфейс Xiaomi. Откройте **Настройки → Настройки устройства → PatchWall**. Если есть переключатель запуска PatchWall по умолчанию (**Set PatchWall as default launcher**), выключите его и перезагрузите ТВ. [На некоторых Mi TV он есть][patch], для вашей прошивки это не подтверждено.
* **[Xiaomi TV+][tvru]** — видеосервис. Проверьте его настройки автозапуска и выбор источника при включении ТВ, если они доступны. Оставьте заводской лаунчер включённым.

## 3. Дополнительный запуск после загрузки

Если Xiaomi по-прежнему открывается первым или поверх CatTV, выберите **Автонастройка → Запуск и ADB → Запуск после включения ТВ**. На Android 10 и новее вручную выдайте CatTV специальное разрешение **Поверх других приложений**, затем вернитесь в CatTV и включите опцию. Если такого разрешения нет или вы не хотите его выдавать, пропустите этот шаг.

[Разрешение позволяет показывать окна поверх любых приложений][overlay]. CatTV таких окон не создаёт. Через пять секунд после [сигнала Android о завершении загрузки][boot] CatTV один раз просит систему открыть главный экран, только если экран активен и разблокирован. Функция не запускает службу и не срабатывает при выходе из сна. [Android может ограничить запуск][limits].

**Как отменить.** Выключите **Запуск после включения ТВ**, отзовите разрешение **Поверх других приложений** у CatTV. Выберите прежний домашний экран в Android. Если закрепляли через ADB, можно снова подключить локальный ADB и выбрать **Вернуть прежний экран**. Проверьте «Домой» и выключите отладку.

## English

**Back** on the CatTV main screen now keeps you in CatTV even when launched as an app. If CatTV is not your default Home app, use **Personalise → Exit CatTV** to leave.

### 1. Test the Home button

Open **Auto setup → Startup and ADB → Choose Home app**. Select CatTV in Android. Open another app and briefly press **Android TV Home**. [Some Xiaomi remotes][remote] have a separate **Mi / PatchWall** button. CatTV does not intercept it.

If Home still opens the stock launcher, set up [local ADB](ASSISTANT.md) as the TV owner and choose **Pin CatTV via ADB** on the same tab. CatTV checks and saves the previous Home app and verifies the change. It skips the change if Android returns a chooser instead of a specific launcher. All apps remain enabled. Test Home again and turn debugging off.

### 2. If Xiaomi opens first

**Restart** from the power menu. [A short power press][power] may put the TV to sleep. Waking can resume the last app or HDMI input.

If Home opens CatTV but Xiaomi appears at startup, check **Android Settings → Apps** or hold OK on the app tile in CatTV and select **App info**.

* **PatchWall** is Xiaomi’s interface. If available, turn off **Settings → Device Preferences → PatchWall → Set PatchWall as default launcher** and restart. [Some Mi TVs have this setting][patch]. Availability on your firmware is unconfirmed.
* **[Xiaomi TV+][tven]** is a streaming service. Check its auto-start options and the TV’s power-on input settings if available. Keep the stock launcher enabled.

### 3. Optional launch after boot

If Xiaomi still opens before or over CatTV, select **Auto setup → Startup and ADB → Launch after TV startup**. On Android 10 or later, manually grant CatTV **Display over other apps** in Android’s special app access settings, then return and enable the option. Skip this step if the permission is unavailable or you prefer to leave it off.

[This permission allows windows over other apps][overlay]. CatTV draws no overlay. Five seconds after [Android signals boot completion][boot], CatTV makes one launch request if the screen is interactive and unlocked. This feature runs no service and does not trigger on wake. [Android may restrict the launch][limits].

**To undo**, turn off **Launch after TV startup** and revoke **Display over other apps** for CatTV. Select your previous Home app in Android. If you pinned CatTV via ADB, you can reconnect local ADB and choose **Restore previous Home**. Test Home and turn debugging off.

[remote]: https://i01.appmifile.com/webfile/globalimg/Global_UG/Mi_Ecosystem/Mi_TV_4A_100_cm_40/en_V1.pdf#page=4
[power]: https://www.mi.com/global/support/faq/details/KA-06633/
[patch]: https://gadgetstouse.com/blog/2021/09/28/remove-patchwall-as-default-launcher-on-mi-tv/
[tvru]: https://www.mi.com/kz-ru/support/article/KA-201027/
[tven]: https://www.mi.com/in/product/xiaomi-smart-tv-a-series-2024/faq/
[overlay]: https://developer.android.com/reference/android/Manifest.permission#SYSTEM_ALERT_WINDOW
[boot]: https://developer.android.com/reference/android/content/Intent#ACTION_BOOT_COMPLETED
[limits]: https://developer.android.com/guide/components/activities/secure-bal
