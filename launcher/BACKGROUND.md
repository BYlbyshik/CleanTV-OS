# Фоновые приложения CatTV · Background apps

Xiaomi MiTV-MSSP3 · Android TV 11 · `RTT2.211214.001.1065` · [English](#english)

## Анализ процессов

Подключите [локальный ADB](ASSISTANT.md) и откройте **Автонастройка → Фоновые приложения → Анализ процессов**. Снимок показывает запущенные пользовательские приложения. Для указанной сборки CatTV также сверяет установленные пакеты со списком ниже. Наличие пакета само по себе не подтверждает фоновую активность или передачу данных.

**RSS** — примерный объём оперативной памяти, занятой процессом. [Общие страницы памяти][rss] могут учитываться несколько раз. Сумма значений не показывает, сколько памяти освободится.

Для системного компонента можно открыть **О приложении** в Android. CatTV не отключает пакеты. Перед ручным изменением запишите исходное состояние. Меняйте по одному параметру и проверяйте работу ТВ. Если исчезли нужные функции, верните параметр в том же меню. Если сами отключили приложение, выберите **Настройки Android → Приложения → нужное приложение → Включить**.

## Пакеты для ручной проверки · Packages for manual review

| Пакет / Package | Что может измениться / What may be affected |
| --- | --- |
| `com.miui.tv.analytics` | Аналитика MIUI TV / MIUI TV analytics |
| `com.xiaomi.statistic` | Статистика Xiaomi / Xiaomi statistics |
| `com.google.android.feedback` | Отправка отзывов и отчётов Google / Google feedback and reports |
| `com.mitv.tvhome.michannel` | Каналы PatchWall на домашнем экране / PatchWall channel rows |
| `com.google.android.tvrecommendations` | Рекомендации Android TV / Android TV recommendations |
| `com.mitv.tvhome.mitvplus` | Каналы Xiaomi TV+ / Xiaomi TV+ streaming |
| `com.xiaomi.mimusic2` | Музыка Xiaomi / Xiaomi Music |
| `com.mitv.gallery` | Просмотр фотографий / Mi Gallery |
| `com.google.android.play.games` | Игровые функции Google Play / Google Play Games |
| `com.google.android.youtube.tvmusic` | Музыка YouTube / YouTube Music |
| `com.google.android.videos` | Google TV / Play Movies & TV |

Названия сверены с [TidyTV][tidy] и [CleanYourTV][clean]. Это сторонние наблюдения по конкретной сборке. На описанном ТВ Google Play Movies уже был отключён. Сохраните исходное состояние, если не уверены в назначении приложения. Оставьте включёнными PatchWall, штатный домашний экран, Chromecast, обновления прошивки, ТВ-тюнер, HDMI, службы пульта и системные компоненты.

## Автоматическая проверка

Выберите до восьми обычных пользовательских приложений. Проверьте результат вручную, затем при желании включите проверку при возврате домой. Режим **только при нехватке памяти** пропускает автоматическую проверку, пока сам Android не сообщит о нехватке ОЗУ через [`ActivityManager.MemoryInfo.lowMemory`][low]. Для автоматических проверок нужен доступ к ADB.

Перед действием CatTV повторно проверяет выбор владельца, текущий экран, процессы и защищённые службы. При недостатке данных приложение пропускается. Для подходящих приложений CatTV запрашивает [`am kill`][kill] и проверяет, исчезли ли процессы. Android решает, какие фоновые процессы можно завершить. Принудительная остановка (`force-stop`), удаление и очистка данных не применяются.

Приложение может запуститься снова или дольше открываться. Для отмены уберите его из списка и откройте заново. Если автоматизация больше не нужна, выключите её и отключите отладку.

## English

Connect [local ADB](ASSISTANT.md#english-summary) and open **Auto setup → Background apps → Process analysis**. The snapshot shows running user apps. On the exact build above, CatTV also checks installed packages against the table. A package match alone cannot establish activity or data transmission. **RSS** estimates resident memory and includes [shared pages][rss]. Adding the figures can count pages twice and overstate possible savings.

For system entries CatTV only opens Android **App info**. The table draws on [TidyTV][tidy] and [CleanYourTV][clean], both community sources. Play Movies was already disabled on the reported TV. Keep PatchWall, stock Home, Chromecast, OTA updates, tuner, HDMI, remote services and core system components enabled.

Record the original state before any manual change. Test one change at a time and revert it in the same menu if something stops working. If you manually disabled an app, select **Android Settings → Apps → the app → Enable**.

Select up to eight ordinary user apps and test manually before enabling AutoCare on return to Home. The optional **low memory only** mode skips automatic checks unless Android sets [`ActivityManager.MemoryInfo.lowMemory`][low]. AutoCare needs ADB access.

CatTV rechecks your selection, the foreground screen, processes and protected services. It skips uncertain cases, requests [`am kill`][kill] only for eligible selected user apps and checks whether processes disappeared. Android decides which background processes can exit. CatTV never disables, force-stops or uninstalls packages or clears app data.

Apps may restart or take longer to reopen. Remove an app from your selection and reopen it to resume use. Turn off AutoCare and debugging when no longer needed.

[tidy]: https://tidytv.winkle.dev/tv/xiaomi-mitv-mssp3/
[clean]: https://cleanyourtv.site/tv/xiaomi-mitv-mssp3/
[rss]: https://developer.android.com/topic/performance/memory-management
[low]: https://developer.android.com/reference/android/app/ActivityManager.MemoryInfo#lowMemory
[kill]: https://developer.android.com/tools/adb
