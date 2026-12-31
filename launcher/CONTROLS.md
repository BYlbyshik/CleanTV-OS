# Управление ТВ

На главном экране CatTV нажмите ↑ с первого ряда плиток и выберите **шестерёнку** справа. Откроется панель «Управление ТВ». Второй путь — «Оформление» → «Управление ТВ». Используйте ↑ и ↓ для выбора, OK или → для открытия, ← или «Назад» для возврата.

## Скрытые функции

![Скрытые функции на эмуляторе Android](../docs/images/cattv-extras.png)

Откройте **Управление ТВ → Скрытые функции** или удерживайте OK на шестерёнке. Это меню CatTV. Оно не меняет заводскую калибровку и не требует ADB.

* **Проверка пульта** показывает, какие кнопки получает CatTV, их коды, длительность и повторы. Экран не хранит историю. Система может перехватить «Домой», кнопку Mi, входы или регулировку громкости.
* **Проверка экрана** выводит однотонные поля, шкалу серого и цветовые полосы. Стрелками ← и → меняйте изображение. OK возвращает подсказку на несколько секунд. Проверьте изображение глазами. Программа не может определить неисправный пиксель без внешнего датчика. Через минуту бездействия тест закроется.
* **Возможности видео** показывает сведения Android о текущем режиме, размере интерфейса, режимах экрана, HDR и видеодекодерах. Совместимость с фильмом или сервисом требует проверки воспроизведением.
* [Диагностика](DIAGNOSTICS.md) позволяет сохранить локальный отчёт. Ниже доступны только найденные системные разделы, например заставка, субтитры, способы ввода и параметры разработчика.

Кнопка «Назад» возвращает из тестов в меню. Доступность разделов Android зависит от прошивки.

## Источник изображения

1. Выберите **Входы телевизора**. На вкладке «Источники» эту панель открывает кнопка Menu. Кнопка выбора входа на пульте открывает панель, если прошивка передаёт нажатие лаунчеру.
2. Выберите вход или «Эфирное ТВ» и нажмите OK. Android передаст запрос приложению для просмотра ТВ. На главном экране можно открыть тот же источник напрямую с плитки на вкладке «Источники».
3. После подключения кабеля нажмите **Обновить список**. Статусы «Подключено», «Ожидание» и «Не подключено» описывают соединение. Текущий видеосигнал проверяйте на экране ТВ.
4. В «Настройках HDMI и входов» проверьте параметры CEC для управления внешними устройствами. Если прошивка скрывает этот раздел, откройте «Все настройки ТВ» или воспользуйтесь штатным меню.

Android должен предоставить вход и разрешить запуск приложения для просмотра телевизора. Некоторые модели оставляют выбор источника только за штатной кнопкой Source. CatTV не создаёт виртуальные порты и не меняет параметры HDMI при открытии списка.

## Куда выводить звук

Откройте **Аудиовыходы**. В верхней части находятся доступные средства управления звуком, ниже — устройства, о которых сообщает Android. Нажмите OK на устройстве для просмотра сведений. Если драйвер предоставляет данные, отображаются название, поддерживаемые количества каналов и частоты дискретизации.

* **Динамики или саундбар.** В «Настройках звука» выберите динамики ТВ или подключённое устройство. Для ARC/eARC проверьте соответствующий разъём на обоих устройствах и настройки HDMI телевизора. На некоторых прошивках эти параметры есть только в общем меню ТВ.
* **Bluetooth.** Подключите устройство в системном разделе Bluetooth. Вернитесь в «Аудиовыходы» и обновите список.
* **Выбрать аудиовыход.** Начиная с Android 14 можно запросить системное окно выбора. Набор маршрутов определяют прошивка и приложение, которое воспроизводит звук. Если окно недоступно, CatTV сообщает об этом и по возможности открывает настройки звука или общее меню.

Наличие выхода в списке не подтверждает, что сейчас звук идёт через него. Проверьте это при воспроизведении. Выбор HDMI в разделе «Входы телевизора» переключает источник картинки. Для выбора динамиков и ARC/eARC используйте раздел звука.

## Настройки и изоляция

В разделе «Системные настройки» перечислены доступные на конкретном ТВ разделы Android, включая изображение, сеть, Wi-Fi, Bluetooth, трансляцию, приложения, дату и время. Изменения выполняются в системном интерфейсе. Для управления локальным VPN CatTV откройте [«Сетевая изоляция»](PRIVACY.md) на этой панели или в [меню оформления](PERSONALISATION.md). Метка «VPN активен» означает, что туннель установлен. Покрытие зависит от выбранных приложений и возможностей Android.

## TV controls

On the CatTV home screen, press Up from the first row and choose the gear in the top right, or open **Personalise → TV controls**. Use Up and Down to select, OK or Right to open and Back or Left to return.

* **TV inputs** opens a source through Android's TV app. The Inputs tab offers the same sources directly. Press Menu on that tab for input settings. The remote's Input key can also open this panel if Android forwards the key to CatTV. After connecting a cable choose **Refresh list**. Connection labels indicate cable or standby state. Check the picture on the TV to confirm the switch. Try the manufacturer's Source key when no input is exposed.
* **Audio outputs** lists system actions followed by the devices reported by Android. Select a device for its details, including supported channel counts and sample rates when available. Choose **Sound settings** to configure TV speakers or a receiver. Check the correct ARC/eARC sockets and HDMI settings on both devices. Pair headphones via Bluetooth and refresh the list. On Android 14 and later, **Choose audio output** requests the system picker, falling back to sound settings or the main TV menu where possible. Routing depends on the system and player. Verify sound during actual playback.
* **System settings** lists accessible system pages for display, sound, inputs, connectivity, applications and date/time. Check HDMI-CEC in the input settings where provided. **Network isolation** opens the local VPN controls, also available via Personalise. The VPN indicator reports an established CatTV tunnel. Coverage depends on configuration and Android restrictions.

### Hidden features

Hold OK on the gear or open **TV controls → Hidden features**. Test remote keys delivered to CatTV, inspect video modes and decoders, or view nine manual display patterns. Use Left and Right for patterns and OK to show help. The panel test closes after one minute without input. Back returns to the menu. The tests never alter panel calibration. System shortcuts are included only if the device exposes them to CatTV. The [diagnostic report](DIAGNOSTICS.md) is available here too.

## Implementation and verification

`TvControls` reads one local snapshot on the existing launcher worker when the panel opens or the user requests a refresh. It does not poll, store device names or start playback. System shortcuts are restricted to enabled, exported system activities that the launcher can access.

* [TV Input Framework](https://developer.android.com/reference/android/media/tv/TvInputManager#getInputState(java.lang.String)) supplies input states. [TvContract](https://developer.android.com/reference/android/media/tv/TvContract#buildChannelUriForPassthroughInput(java.lang.String)) provides the URI for each passthrough input. The system opens the URI with `ACTION_VIEW`.
* [AudioManager](https://developer.android.com/reference/android/media/AudioManager#getDevices(int)) provides the output inventory. [MediaRouter2](https://developer.android.com/reference/android/media/MediaRouter2#showSystemOutputSwitcher()) requests the route picker on supported versions.
* Standard [Settings intents](https://developer.android.com/reference/android/provider/Settings) are resolved locally. Some [AOSP TvSettings builds](https://android.googlesource.com/platform/packages/apps/TvSettings/%2B/refs/heads/master/Settings/AndroidManifest.xml#737) expose an input settings activity. Its shortcut requires an accessible exported activity on the TV.

`ControlPolicyTest` covers activity access checks, source labels, device names and capability summaries. Hardware acceptance remains per model, revision and firmware. Check every HDMI input with a live source, its standby and unplugged states, live TV, CEC remote control, speaker output and available ARC/eARC, Bluetooth and USB audio. Confirm playback after switching, wake from sleep, return via Home, and record any screens the firmware does not expose.
