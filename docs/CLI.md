# CleanTV CLI

Команды ниже используют имя `cleantv-cli` из пакета DEB. Для отдельной сборки используйте её путь. Обычный вывод — JSON, ход операции и ошибки идут в stderr. Для каждой команды телевизора нужен явный `-s`. Изменяющие команды требуют `--yes`. Сначала откройте `--help`.

```sh
cleantv-cli status
cleantv-cli connect --address 192.168.1.25:5555
cleantv-cli -s SERIAL inspect
cleantv-cli -s SERIAL export --format html
cleantv-cli -s SERIAL sample
cleantv-cli -s SERIAL history
cleantv-cli -s SERIAL packages
cleantv-cli -s SERIAL analyze --package com.android.settings
cleantv-cli -s SERIAL logs
cleantv-cli -s SERIAL screenshot
cleantv-cli -s SERIAL backup --apks
cleantv-cli -s SERIAL plan --profile balanced --upgrade
```

Проверьте устройство, `changes`, `warnings` и `upgrade`. Укажите реальный `id` из результата плана в течение 15 минут. Для отката используйте идентификатор копии из результата применения.

```sh
cleantv-cli -s SERIAL apply --id PLAN --yes
cleantv-cli -s SERIAL launcher_open
cleantv-cli -s SERIAL home_settings
cleantv-cli -s SERIAL backups
cleantv-cli -s SERIAL restore --id SNAPSHOT --yes
```

| Команды | Параметры |
|---|---|
| `status`, `tools`, `set_adb` | Статус, возврат к комплектному ADB или явный выбор доверенного файла `--path` с подтверждением |
| `connect`, `disconnect` | IP и порт через `--address`, при отключении используйте `-s IP:PORT` |
| `pair` | Запустите `--stdin`, введите JSON с полями `op`, `address`, `code` и завершите ввод. Используйте `"op":"pair"`. Код — строка из шести цифр. Не сохраняйте его в файлах и истории команд |
| `backup` | Дополнительные флаги `--apks`, `--media`, `--partitions` независимы. Просмотрите `warnings` в снимке |
| `restore_apk` | `--id SNAPSHOT --package PACKAGE --yes` для отсутствующего пользовательского пакета |
| `plan` | `--profile safe`, `balanced`, `maximum` или `custom`. Для последнего задайте `--scale 0`, `0.5` или `1`. Флаг `--upgrade` включает установку APK |
| `install`, `launcher_install` | Файл `--path` либо встроенный APK. Нужен `--yes` |
| `launch`, `disable`, `enable`, `uninstall` | `--package PACKAGE`. Отключение, включение и удаление требуют `--yes`. Защищённые пакеты блокируются |
| `pull`, `push` | `--remote` с абсолютным путём и `--path` с локальной папкой для получения или файлом для отправки. Отправка требует `--yes` и может заменить файл |
| `interactive`, `shell` | Интерактивный сеанс или отдельная строка `--command`. Нужен `--yes`. Эти операции действуют вне управляемого плана |
| `trim`, `reboot` | Запрос очистки кэша до 1 ГиБ доступного места или перезагрузка. Нужен `--yes` |
| `flash --path FILE`, `fastboot` | Только проверка файла и чтение устройств в режиме Fastboot. Серийный номер не требуется |

В `--stdin` разрешён полный JSON-запрос вместо аргументов. Поля совпадают с [контрактом Studio](../studio/frontend/src/api.ts). Только CLI поддерживает `interactive`. Операция `choose` реализована в окне Studio. Коды сопряжения передаются через stdin ADB. Ввод терминала может отображаться на экране.

For the standalone executable, replace the command name with the actual path. Use an explicit serial, review the plan ID before applying, and keep the returned backup ID. The `--yes` flag confirms a local action. For pairing use a JSON request over standard input. No flashing command writes a partition.
