# Проверка изоляции приложения

Отдельный проект Gradle собирает только тестовый APK `org.cleantv.netprobe`. В лаунчер и релизные пакеты он не входит. Приложение запрашивает только `INTERNET`. Оно открывает TCP-соединение с `10.0.2.2:35671` и ждёт один байт со значением 1. В Android Emulator этот адрес ведёт на локальную петлю компьютера. DNS и внешние серверы в проверке не участвуют. В журнал и на экран попадает только `SUCCESS` или `FAILURE`.

Потребуются PowerShell 7, JDK 17 или 21, Android SDK с API 35, Build Tools 35.0.0, Platform Tools и переменная `ANDROID_HOME`. Заранее создайте отдельный AVD **CleanTVShield35** с AOSP API 35 x86_64. Команды ниже рассчитаны на Windows. Выполняйте их из корня репозитория в каталоге с латинским путём. Для другой установленной версии Build Tools добавьте к команде Gradle, например, `-PbuildToolsOverride=37.0.0`.

1. В первом терминале запустите ответчик. Он слушает только `127.0.0.1:35671`, не записывает трафик и завершится через три часа или по Ctrl+C.

   ```powershell
   ./tests/isolation/Listen.ps1
   ```

2. Во втором терминале соберите тест и запустите эмулятор с отдельным сервером ADB. При первой сборке Gradle может понадобиться интернет для загрузки зависимостей.

   ```powershell
   ./launcher/gradlew.bat -p tests/isolation assembleDebug
   $env:ANDROID_ADB_SERVER_PORT = '5043'
   $env:ADB_SERVER_SOCKET = 'tcp:127.0.0.1:5043'
   & "$env:ANDROID_HOME/platform-tools/adb.exe" -P 5043 start-server
   Start-Process "$env:ANDROID_HOME/emulator/emulator.exe" -ArgumentList '-avd CleanTVShield35 -port 5584 -no-snapshot'
   ```

3. Дождитесь загрузки. Установите проверяемую версию CleanTV Launcher на этот AVD. Запустите контрольную проверку до включения изоляции. Скрипт проверяет имя и тип эмулятора, устанавливает APK только при `-Install` и читает результат нового процесса по PID.

   ```powershell
   $test = './tests/isolation/Test-Isolation.ps1'
   & $test -Serial emulator-5584 -Install -Expected SUCCESS
   ```

4. В CleanTV изолируйте только **TCP Probe**, подтвердите системный запрос VPN. Повторите проверку, не останавливая ответчик.

   ```powershell
   & $test -Serial emulator-5584 -Expected FAILURE
   ```

5. Снимите изоляцию и убедитесь, что соединение снова работает.

   ```powershell
   & $test -Serial emulator-5584 -Expected SUCCESS
   ```

Учитывайте все три результата вместе. Одиночный `FAILURE` возможен при остановленном ответчике или незавершённой загрузке Android. Проверка охватывает один TCP-маршрут эмулятора. Она не доказывает блокировку других протоколов, адресов или приложений на физическом ТВ.
