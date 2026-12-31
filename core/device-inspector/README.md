# device-inspector

`inspect(shell)` получает профиль только чтением. Передайте замыкание `|cmd| target.read(cmd)` из adb-engine. При отсутствии системных свойств функция возвращает ошибку, а частичные результаты отмечает в `warnings`. Списки приложений и домашний экран относятся к пользователю Android 0. Признак `root` означает UID 0 текущей оболочки ADB. Модуль не запускает su.

Значения с суффиксом `_mb` указаны в МиБ. Объём накопителя относится к файловой системе /data. Разрешение учитывает переопределение wm. Число ядер определяется по видимым CPU. Частоты берутся из cpufreq, при недоступности используются опубликованные cpu MHz из /proc/cpuinfo. Объявление видеокодека в XML не подтверждает воспроизведение. Раздел recovery и свойства загрузчика сами по себе не подтверждают совместимость прошивки.

Для передачи отчёта используйте `export(&profile, "json")`, `"txt"` или `"html"`. Внутренний Profile содержит полные диагностические данные. Экспорт скрывает fingerprint, домашний экран, сетевые записи, имена процессов, несистемных и неопределённых пакетов, некоторые пути и распознаваемые идентификаторы. Перед публикацией проверьте оставшиеся сведения о модели, сборке и системных приложениях.

Проверка — `cargo test --locked -p device-inspector`. Для дополнительного теста на авторизованном устройстве задайте переменные среды `CLEANTV_ADB` с полным путём к adb, `CLEANTV_SERIAL` с идентификатором устройства и при необходимости `CLEANTV_TEST_PACKAGE` с именем установленного пакета. Затем выполните `cargo test --locked -p device-inspector --test on_device -- --ignored --nocapture`. Тест ожидает доступ к сведениям об ОЗУ, разделе /data, пакетах и процессах.

## English

Read-only Android inspection. A profile holds private data. Use the redacted export before sharing and review the result. The opt-in on-device test exercises adb-engine, profile collection, JSON round-trip, monitoring and package analysis. It requires an explicitly selected target and never flashes or changes settings.
