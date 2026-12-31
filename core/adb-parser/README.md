# adb-parser

Библиотека разбирает текст Android без запуска команд. Функции `getprop`, `dumpsys`, `pm`, `ps`, `top`, `df`, `free`, `meminfo`, `cpuinfo`, `logcat`, `settings`, `ip` и `wm` возвращают типизированный `Report<T>`. Доступные строки сохраняются даже при частичном отказе в доступе. Поле `issue` различает пустой ответ, отказ, недоступную команду и неизвестный формат. `packages` возвращает упрощённый список без сведений об ошибке.

Поля `*_kb` выражены в КиБ. Для `free -k` применяйте `free`, для вариантов вывода в байтах — `free_with_units(raw, 1)`. Для оценки нагрузки CPU нужны два чтения `stat`. Первое показание и сброс счётчика не дают процента загрузки. Утилиты разных производителей могут отличаться, поэтому неизвестные значения остаются пустыми.

Проверка — `cargo test --locked -p adb-parser`. Синтетические примеры в тестах покрывают разные заголовки toybox и toolbox, значения с единицами, многократные строки, CRLF и ограничение доступа.

## English

Typed parsers for Android diagnostic output. Read both the value and optional issue in each report. Raw diagnostic data may be sensitive. Use the inspector's redacted export for sharing.
