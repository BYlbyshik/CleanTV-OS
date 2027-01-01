# Диагностика CatTV

В 0.3.6 проверяйте **Запуск через ADB** и **Проверять отключённые при старте** после полной перезагрузки. Сверьте порт и авторизацию локального ADB. Смена порта сбрасывает оба режима. Для [запуска](STARTUP.md) на экране должен быть распознанный штатный HOME. Для [проверки пакетов](BACKGROUND.md#проверка-при-загрузке) при недоступном ADB возможна одна повторная попытка.

Если после ручного включения в Android пакет снова отключился, проверьте список в CatTV. Для отмены выберите **Автонастройка → Фоновые приложения → нужный пакет → Восстановить**.

В 0.3.4 сравните «Основной HOME», «Системный HOME при загрузке» и роль CatTV. Запрос при загрузке проверяется без категории DEFAULT. Фактическое открытие проверьте после перезагрузки. В Android 11 при включённом ускорении отдельно записывается запрос быстрого возврата через ADB или отсутствие подтверждения. Снимок активностей используется для проверки штатного экрана в памяти и в файл не попадает.

In 0.3.4 compare the current Home, Home at boot (resolved without DEFAULT) and the CatTV role. Verify the result after reboot. On Android 11, quick return events indicate an ADB launch request or lack of confirmation. The activity dump is discarded after the foreground check.

В 0.3.3 строки «Прямой выбор HOME» и «Прямой вход в специальные возможности» показывают наличие доступной системной страницы. Раздел может быть доступен через общие настройки даже при отрицательном результате. Для проверки [режима кнопки «Домой»](STARTUP.md) включите запись, перейдите в другое приложение и нажмите домик на пульте. Сравните получение сигнала, запрос запуска и открытие CatTV. Запись об изменении системного пакета содержит только код результата. Адреса, команды, содержимое окон и список кнопок в журнал не записываются.

In 0.3.3 the direct settings indicators report available Android handlers. The same sections may still exist inside TV settings. With recording enabled, test Home from another app and compare the system button signal, launch request and actual appearance of CatTV. Only fixed outcome codes are recorded for package changes.

Начиная с 0.3.2 отчёт отдельно показывает состояние «Возврата в CatTV». При включённой записи видны запрос возврата и ошибки запуска. Сам запрос не подтверждает, что система показала CatTV. Сопоставьте его с событием открытия лаунчера и тем, что видите на экране.

Since 0.3.2 the report shows the optional Home return service separately. When recording is enabled, check return requests and errors against subsequent launcher events. A request alone does not confirm that Android displayed the launcher.

![Состояние и события CatTV на эмуляторе](../docs/images/cattv-diagnostics.png)

1. Откройте **Автонастройка → Диагностика**. Снимок системы доступен без ADB и записи журнала. Стрелка вправо переводит фокус в отчёт, ↑ и ↓ прокручивают текст, ← возвращает к кнопкам.
2. Выберите **Включить запись**. Воспроизведите проблему. Для проверки включения сделайте полную перезагрузку ТВ. Если открылся другой экран, вручную запустите CatTV и снова откройте диагностику.
3. Нажмите **Обновить**. Сравните «Основной HOME», системную роль и дополнительный запуск. Если HOME указывает на другой пакет, откройте [настройку запуска](STARTUP.md). Если выбран CatTV, а на экране всё равно открывается Xiaomi, проверьте отдельный запуск PatchWall, Xiaomi TV+ и поведение после сна.
4. **Сохранить на ТВ** создаёт файл `Download/CatTV/CatTV-<время>.txt` на Android 10 и новее. На Android 6–9 файл сохраняется в каталоге приложения. **Сохранить TXT в…** открывает выбор локального файла, например на флешке, если Android поддерживает такой выбор. Если файлового диалога нет, используется сохранение на ТВ.
5. Нажмите **Остановить запись**. Кнопка **Очистить журнал** удаляет события в приложении. Экспортированные копии удаляются отдельно через файловый менеджер.

Журнал выключен по умолчанию. При включении локально сохраняются последние 160 событий CatTV. Время в UTC. Событие `boot_open` подтверждает попытку открыть экран. Проверьте, следуют ли за ним `launcher_start`, `home_intent` или `return_to_home`. CatTV не наблюдает за содержимым других приложений и не может по этому журналу установить, какое из них оказалось поверх него.

Отчёт содержит модель, версию ОС, идентификатор сборки, время работы, доступную память, сведения о HOME, режимах VPN и очистки, счётчики последнего прохода и события CatTV. В нём нет полного Logcat, серийного номера, Netflix ESN, паролей, ключей или сетевых адресов. Просмотрите файл перед передачей. Приложение само его никуда не отправляет.

## English

In 0.3.6 test **Launch via ADB** and **Check disabled apps at startup** after a full restart. Check local ADB authorization and the connection port. Changing the port resets both options. [Launch via ADB](STARTUP.md#english) needs the recognized stock Home in front. [Startup package checks](BACKGROUND.md#startup-checks) can retry once when ADB is unavailable.

If a package you enabled manually in Android becomes disabled again, check the CatTV list. To undo, select the saved package in **Auto setup → Background apps** and choose **Restore**.

Open **Auto setup → Diagnostics**. The device snapshot works without ADB or logging. Enable recording, reproduce the issue, then open the report and refresh it. For startup issues test a full restart separately from wake. Check the resolved Home package and Home role. A boot request alone does not confirm that CatTV stayed in front.

The log is off by default. It keeps up to 160 local CatTV events in UTC. Save on TV writes a TXT file to `Download/CatTV` on API 29+ or app storage on older Android. The file picker requests a local destination, with a fallback if the picker is absent. Stop recording and clear the log after testing. Delete exported copies separately. Review the report before sharing. CatTV does not upload it.
