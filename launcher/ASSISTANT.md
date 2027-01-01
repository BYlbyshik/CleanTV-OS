# Помощник CatTV 0.3.6

[English](#english-summary) · [Выбор HOME и запуск / Startup](STARTUP.md) · [Анализ процессов / Process analysis](BACKGROUND.md) · [Диагностика и журнал / Diagnostics](DIAGNOSTICS.md)

Откройте CatTV и выберите **Автонастройка** в верхней строке. Помощник работает на самом телевизоре. Проверьте, что с пульта доступны системные настройки и источники сигнала. Оставьте заводской лаунчер включённым для возврата к нему.

## Настроить через ADB

1. В профиле владельца подключите [локальный ADB](#локальный-доступ-adb). Отладку и нужные разрешения вы включаете в Android самостоятельно.
2. Откройте **Автонастройка → Запуск и ADB → Настроить через ADB**. CatTV прочитает текущее состояние ТВ и покажет план. До подтверждения настройки остаются прежними.
3. Оставьте отмеченными нужные действия и нажмите **Применить**. Проверьте результат для каждого пункта. Откройте другое приложение и нажмите «Домой» на пульте.

![План на эмуляторе Android 11 с доступом поверх окон](../docs/images/cattv-adb-plan.png)

CatTV предлагает назначить себя домашним экраном, когда может определить и сохранить прежний HOME для отката. На Android 11 при неудаче возможен **Быстрый возврат через ADB**, если распознан штатный экран и доступна служба возврата или выдан доступ «Поверх других приложений». Если доступа поверх окон нет, на Android 11 при известном штатном HOME можно выбрать [Запуск через ADB](STARTUP.md). Он срабатывает после полной загрузки, если на экране штатный HOME.

На MiTV-MSSP3 с Android TV 11 и сборкой `RTT2.211214.001.1065` можно отдельно отметить проверенные пакеты PatchWall, Xiaomi TV+, рекомендаций Android TV, аналитики Xiaomi, Xiaomi Statistic и Google Feedback. После отключения могут пропасть потоковые каналы и форма отправки отзывов и отчётов Google. Кнопка Mi может перестать работать. **Каналы PatchWall** отключаются отдельно в [анализе процессов](BACKGROUND.md). На других устройствах план не меняет системные пакеты.

**Проверять отключённые при старте** — дополнительный выбор для этой сборки. Проверьте перечень. В него попадут успешно отключённые по плану пакеты и прежние подтверждённые отключения через CatTV. Даже после ручного включения в Android пакет из списка может [отключиться снова](BACKGROUND.md#проверка-при-загрузке). Для проверки и запуска через ADB нужен заранее авторизованный локальный ADB. Смена порта сбрасывает оба режима.

**Откат.** Выключите **Запуск и ADB → Проверять отключённые при старте**, чтобы прекратить проверки. Чтобы вернуть только один пакет, подключите локальный ADB и выберите **Фоновые приложения → нужный пакет → Восстановить**. Если меняли HOME, выберите **Запуск и ADB → Вернуть прежний экран**. Отключите ненужные режимы запуска и возврата. Сделайте это до удаления CatTV или очистки данных.

| Вкладка | Действие | Требования |
| --- | --- | --- |
| **Запуск и ADB** | Назначить домашний экран через локальный ADB или меню Android | Прошивка разрешает смену HOME |
| **Анимации** | Просмотреть и применить план сокращения системных анимаций, вернуть исходные значения | Локальный ADB с правом читать и менять указанные настройки |
| **Фоновые приложения** | Проверить выбранные приложения вручную или при возврате на главный экран, открыть анализ процессов | Локальный ADB с доступом к данным о пакетах, службах и процессах |

Русский язык сообщений выбирается по языку системы. Для остальных языков используется английский.

## Запуск и ADB

На Xiaomi MiTV-MSSP3 сначала проверьте, какой экран открывает «Домой». Если это другой лаунчер, подключите локальный ADB по инструкции ниже. В разделе **Автонастройка → Запуск и ADB** нажмите **Проверить ADB**, затем **Закрепить CatTV через ADB**, если кнопка доступна. Подтвердите смену. CatTV сохранит проверенный прежний HOME. Если ADB недоступен или прежний экран не определён, попробуйте **Выбрать домашний экран** в том же разделе.

Сверьте **Диагностика → Основной HOME** с пакетом `org.cleantv.launcher`. Нажмите **Проверить «Домой»**, затем откройте приложение и нажмите кнопку с домиком на пульте. Прошивка может назначить кнопке другое действие. Для отмены через ADB выберите **Вернуть прежний экран**. Системный выбор отменяется в меню приложений по умолчанию Android.

**Запуск после включения ТВ** можно настроить и отдельно. CatTV однократно запрашивает запуск при получении `BOOT_COMPLETED`, если экран активен и разблокирован. Когда придёт сигнал и разрешит ли система запуск, зависит от прошивки. [Как отличить полную загрузку, выход из сна и резервный возврат](STARTUP.md).

## Локальный доступ ADB

Обычному домашнему экрану ADB не требуется. Для изменения системных анимаций и работы с процессами нужен разрешённый владельцем доступ к Android Debug Bridge на этом же телевизоре. Помощник соединяется только с `127.0.0.1`. Разрешение Android `INTERNET` позволяет открыть локальный сокет. Указывать другой хост или отправлять произвольные команды через помощника нельзя.

1. В профиле владельца откройте параметры разработчика Android. Найдите доступный на телевизоре режим отладки по сети. Отдельные модели поддерживают только USB или запрещают подключение к собственному адресу.
2. Укажите **порт подключения** ADB. По умолчанию используется `5555`, допустимы порты от 1024 до 65535. Сверьте номер с экраном самого телевизора. Если Android показывает запрос на доступ, подтвердите только своё подключение.
3. На Android 11 и новее при наличии беспроводной отладки можно вручную выполнить сопряжение. Введите **порт сопряжения** и шестизначный код из системного окна. Для последующей работы используйте порт подключения. Эти номера могут отличаться и меняться.
4. Если подключение не подтверждено, проверьте текущий порт и авторизацию. Без необходимых команд помощник пропускает операцию. Доступ root не запрашивается.

Ключ локального клиента хранится в Android Keystore. Помощник не сохраняет код сопряжения в настройках. Включение сетевой отладки в самом Android может сделать ADB доступным и с других устройств в вашей сети. Используйте доверенную сеть и выключайте отладку, когда эти функции больше не нужны. Без доступа к ADB автоматическая проверка фона работать не сможет.

## Анимации и откат

Выберите профиль и просмотрите план перед применением. Профиль ограничивает длительность переходов. Фактическая скорость запуска приложений зависит также от самого телевизора и приложений.

| Профиль | Предельный коэффициент |
| --- | --- |
| Безопасный | 0,75× |
| Сбалансированный | 0,5× |
| Максимальный | 0× |

Меняются только `window_animation_scale`, `transition_animation_scale` и `animator_duration_scale` в пространстве глобальных настроек Android. Они влияют на всю систему. Уже уменьшенные значения не увеличиваются. Отсутствующая настройка при планировании считается равной 1×. При восстановлении созданная запись удаляется, чтобы снова действовало системное значение.

До первой записи помощник сохраняет исходные значения и план в закрытых настройках приложения. Одновременно хранится один план. Чтобы применить другой профиль, сначала восстановите предыдущие значения. Каждая запись проверяется повторным чтением. Если данные изменились между просмотром и применением, проверьте настройки и сформируйте план заново.

При сбое помощник пытается отменить выполненные шаги в обратном порядке. Если подтверждение не получено, сохранённый план остаётся доступен. Восстановите подключение и повторите возврат исходных настроек. При откате затрагиваются только параметры из плана. Уже восстановленные значения пропускаются. Если значение отличается и от исходного, и от запланированного, помощник сохраняет ручное изменение и прекращает операцию. Сверьте коэффициенты в параметрах разработчика.

**Перед очисткой данных или удалением CatTV восстановите анимации.** Удаление данных приложения может стереть план, оставив глобальные настройки Android изменёнными.

## Фоновые приложения

![Результат автоматической остановки тестового приложения на эмуляторе Android 15](../docs/images/launcher-care.png)

Выберите до восьми обычных пользовательских приложений из доступных для запуска. По умолчанию список пуст и автоматическая проверка выключена. Начните с ручного запуска. Если результат подходит, включите проверку при возврате на главный экран. При изменении списка или порта подключения автоматическую проверку нужно включить заново.

Интервал 10, 30 или 60 минут задаёт минимальную паузу после последнего сохранённого отчёта. По умолчанию это 30 минут. Проверка начинается примерно через 2,5 секунды после возврата на главный экран, если у CatTV остался фокус и пауза прошла. Отдельного фонового таймера нет. При сбое подключения автоматический режим может приостановиться. Проверьте ADB и включите его повторно.

Перед запросом на завершение фоновых процессов помощник проверяет профиль Android 0, список пользовательских и системных пакетов, UID приложения, активные службы, медиасеансы и текущий экран. Он исключает домашние экраны, клавиатуры, службы специальных возможностей, администраторов устройства, VPN и другие распознанные защищённые компоненты. При активном VPN, неизвестном формате ответа или отсутствии необходимых прав проверка может пропустить все приложения.

Для подходящего пользовательского приложения выполняется один запрос `am kill --user 0 ПАКЕТ`. Android сам решает, какие фоновые процессы можно завершить. Затем помощник повторно читает список процессов. Автоочистка не отключает приложения, не удаляет их и не очищает данные.

| Категория отчёта | Как её читать |
| --- | --- |
| Завершены | После запроса прежние PID исчезли, процессов с именем пакета и его дочерних процессов не обнаружено |
| Остались | Процесс сохранился, запустился снова или прежний PID всё ещё присутствует |
| Пропущены | Приложение не запущено, защищено, изменилось во время проверки или результат не удалось подтвердить |

Счётчики относятся к приложениям. Они не показывают объём освобождённой памяти. Android может снова запустить приложение. Чтобы оно больше не проверялось, уберите его из списка. Чтобы прекратить автоматические проверки, выключите их на вкладке **Фоновые приложения**.

### Системные приложения Xiaomi

На MiTV-MSSP3 с Android TV 11 и сборкой `RTT2.211214.001.1065` откройте **Автонастройка → Фоновые приложения → Анализ процессов**. Действие **Отключить PatchWall и Xiaomi TV+** может оставить вас без меню PatchWall, кнопки Mi, потоковых каналов и автозапуска Xiaomi TV+. **Каналы PatchWall** отключаются отдельно и могут исчезнуть из штатного меню. Пара **Отключить рекомендации и аналитику** доступна отдельно. Выбирайте по одному пакету в строках **ADB**, если хотите проверить эффект каждого изменения.

Проверьте выбранные пакеты и подтвердите **Проверить и отключить**. Для PatchWall, его каналов и Xiaomi TV+ нужны доступный Android TV Home, подтверждённый HOME и проверка служб ТВ-входов. При неполных данных пакет пропускается. Проверьте результат для каждого приложения. [Условия, источники и откат](BACKGROUND.md). На физическом MiTV-MSSP3 эти действия в CatTV не тестировали.

## English summary

1. Enable and authorize local ADB in the TV owner profile. CatTV cannot turn on debugging or grant its own permissions.
2. On the TV, open **Auto setup → Startup and ADB → Set up via ADB**. CatTV reads the current state on request. Review the plan, select the actions you want and choose **Apply**. Check each result and test Home from another app.
3. To stop startup checks, turn off **Startup and ADB → Check disabled apps at startup**. To undo an individual change, reconnect local ADB, select the saved package in **Background apps** and choose **Restore**. In **Startup and ADB**, select **Restore previous Home** if needed and turn off optional startup and return modes before clearing data or uninstalling CatTV.

CatTV offers Home assignment when it can identify and save the previous Home for recovery. If assignment fails on Android 11, **Quick return via ADB** requires a recognized stock Home and either the return service or permission to display over other apps. Without overlay access, Android 11 can offer [Launch via ADB](STARTUP.md#english) for a recognized stock Home. It requests CatTV after boot only when that Home is in front.

On MiTV-MSSP3 running Android TV 11 build `RTT2.211214.001.1065`, choose verified packages individually for PatchWall, Xiaomi TV+, Android TV recommendations, Xiaomi analytics, Xiaomi Statistic and Google Feedback. Changes can affect the Mi key, streaming channels and the Google feedback and reporting form. **PatchWall channels** remain a separate choice in [Process analysis](BACKGROUND.md#english). The plan leaves system packages unchanged on other devices.

**Check disabled apps at startup** is optional on this build. Review the list. Only apps successfully disabled by the plan or previously disabled with a confirmed CatTV record qualify. If you manually enable one in Android, CatTV may [disable it again](BACKGROUND.md#startup-checks). Both this check and Launch via ADB need previously authorized local ADB. Changing the port resets both options.

On Xiaomi MiTV-MSSP3, open **Auto setup → Startup and ADB**. If another Home is selected, connect local ADB, select **Test ADB** and then **Pin CatTV via ADB** when available. Confirm the change. CatTV saves the verified previous Home. If ADB is unavailable or the previous Home is unclear, try **Choose Home app**. Check **Diagnostics → Default HOME** for `org.cleantv.launcher`, select **Test Home**, then press Home on the remote from another app. Keep the factory launcher enabled. Undo via **Restore previous Home** with ADB or the Android default apps menu.

**Launch after TV startup** can also be set separately. CatTV requests a launch once on `BOOT_COMPLETED` with an interactive, unlocked display. Delivery and launch timing depend on the firmware. [Startup and fallback behaviour](STARTUP.md#english).

**Animations** and **Background apps** require owner-authorized ADB on the same TV. The local client connects only to `127.0.0.1`, using port 5555 by default. When wireless debugging supports manual pairing on Android 11 or later, use the temporary pairing port and six-digit code, then switch to the connection port. The TV's own ADB service may also listen on the network. Disable debugging when it is no longer needed.

The three animation presets cap global animation scales at 0.75×, 0.5× or 0×. Lower values are preserved. Review the plan before applying it. One local recovery plan is kept. Each change is verified and a failed operation triggers a best-effort rollback. Manual edits are protected. Restore the original values before changing profiles, clearing app data or uninstalling.

Choose up to eight launchable user apps for background care. Automatic checks are off by default. They run only on a return to CatTV after a cooldown of 10, 30 or 60 minutes, defaulting to 30. Changing the port or selection turns automatic checks off. Protected roles, active services, media sessions and uncertain states are skipped. Android decides whether it can stop background processes. The report distinguishes verified disappearance, remaining processes and skipped or unconfirmed results. No amount of freed memory is inferred.

On MiTV-MSSP3 with Android TV 11 build `RTT2.211214.001.1065`, open **Auto setup → Background apps → Process analysis**. **Disable PatchWall and Xiaomi TV+** may affect the PatchWall menu and Mi key and removes access to Xiaomi TV+ streaming channels and auto-start. **PatchWall channels** is a separate choice for stock Home rows. **Disable recommendations and analytics** remains separate. Choose a single **ADB** row to test one change at a time.

Review your selection and confirm **Check and disable**. PatchWall, its channels and Xiaomi TV+ require Android TV Home to remain available, a verified default Home and a TV input service check. Missing information blocks the action. Review each result. See [checks, sources and recovery](BACKGROUND.md#english). These CatTV actions have not been tested on a physical MiTV-MSSP3.
