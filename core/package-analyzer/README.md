# package-analyzer

`analyze(shell, package)` проверяет имя пакета и сопоставляет точные результаты менеджера пакетов с `dumpsys package` и таблицей процессов. Оценивается состояние для пользователя Android 0. Значение enabled=0 в дампе означает режим по умолчанию, поэтому статус уточняется по спискам включённых и выключенных пакетов.

`permissions` объединяет доступные названия запрошенных и зарегистрированных разрешений. Само присутствие разрешения в списке не доказывает его выдачу. `dependencies` показывает библиотеки из дампа. `exported` включает только компоненты с явным признаком exported=true. На многих версиях Android этот признак отсутствует в выводе. RSS и CPU суммируются для точного имени приложения и дочерних процессов с префиксом имени пакета и двоеточием. RSS может учитывать общие страницы несколько раз.

Категории `critical`, `manufacturer`, `advertising`, `analytics`, `preinstalled`, `user` и `unknown` предназначены для просмотра. Классификация по имени и наличию системного флага не подтверждает личность издателя или безопасное отключение. Модуль не изменяет пакеты.

Проверка — `cargo test --locked -p package-analyzer`.

## English

Read-only, advisory package classification. Components must be explicitly marked as exported in the shell dump. Empty lists may indicate missing access. No category authorises disabling a package.
