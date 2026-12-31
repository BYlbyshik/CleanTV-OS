# Сборка и выпуск · Build and release

## Зависимости разработчика

Используйте 64-разрядные Windows с Visual Studio C++ Build Tools, Windows SDK и WebView2 либо Ubuntu 24.04 amd64. Обычным пользователям нужны только файлы [релиза](https://github.com/BYlbyshik/CleanTV-OS/releases). Для разработки использованы Rust 1.92+ через rustup, Cargo, Node.js 22.19+, npm, JDK 21, Android SDK Platform 35 и Build Tools 35.0.0. Gradle 8.14.3 загружается обёрткой с проверкой SHA-256. Указывайте `ANDROID_HOME` на каталог SDK. В Windows для сборки Gradle используйте короткий путь без кириллицы и пробелов.

```sh
git clone https://github.com/BYlbyshik/CleanTV-OS.git
cd CleanTV-OS
npm --prefix studio/frontend ci
npm --prefix studio/frontend test
npm --prefix studio/frontend run build
cargo test --locked --workspace --release
```

В Ubuntu сначала установите системные библиотеки.

```sh
sudo apt update
sudo apt install build-essential pkg-config libwebkit2gtk-4.1-dev librsvg2-dev libgtk-3-dev libssl-dev libxdo-dev libayatana-appindicator3-dev
```

## Android

```sh
cd launcher
./gradlew testDebugUnitTest lintDebug assembleRelease assembleDebug
cd ..
```

В Windows используется `gradlew.bat`. Релизный вариант находится в `launcher/app/build/outputs/apk/release/app-release-unsigned.apk`. Чтобы подписать собственную первую сборку в Windows, выполните `./launcher/Sign-Local.ps1 -CreateKey`. Для следующих сборок опускайте `-CreateKey`. Результат сохраняется в `out/CleanTV-Launcher.apk`. Ключ и пароль под защитой DPAPI остаются вне проекта. Храните резервную копию ключа и безопасный способ восстановления пароля. Файл DPAPI привязан к профилю Windows. Отдельная копия без доступа к этому профилю может оказаться непригодной.

В Linux подпишите выпуск своей существующей парой через `apksigner sign --ks /path/to/your-keystore --out out/CleanTV-Launcher.apk launcher/app/build/outputs/apk/release/app-release-unsigned.apk` после создания каталога `out`. Проверьте `apksigner verify --verbose --print-certs out/CleanTV-Launcher.apk`. Для тестовой сборки можно скопировать `app-debug.apk` в тот же путь. Отладочную подпись нельзя использовать для обновления опубликованного APK. Подробнее в [инструкции лаунчера](../launcher/README.md).

## Studio и CLI

Консольная утилита без встроенного SDK собирается командой `cargo build --locked --release -p cleantv-cli`. Для разработки Studio перейдите в каталог `studio` и выполните `./frontend/node_modules/.bin/tauri dev` либо `.\frontend\node_modules\.bin\tauri.cmd dev` в Windows. В режиме разработки доступен ADB из Android SDK. Функции встроенного APK требуют упаковки.

Выполните из корня проекта после подготовки APK.

```powershell
.\scripts\package-windows.ps1
```

В Ubuntu используйте отдельное дерево с зависимостями npm для Linux. При сборке из WSL с уже подготовленным в Windows каталогом `dist` повторная сборка интерфейса в общем каталоге не нужна.

```sh
node scripts/tools.mjs linux
bash scripts/package-linux.sh
bash tests/deb.sh out/CleanTV-Studio-0.1.0-amd64.deb
```

Файлы находятся в `out`. Скрипт подготовки инструментов проверяет хеш закреплённого архива Android Tools. Функция Cargo `bundled` встраивает двоичные файлы и APK. Пакет Windows использует NSIS и автономный WebView2. Пакет DEB собирается с помощью dpkg-deb. На этапе сборки нужен интернет для зависимостей. Приложения не загружают инструменты с сервера при запуске.

## Выпуск

1. Согласуйте версию Cargo, Tauri, npm, Gradle и увеличьте Android versionCode. Обновите журнал и отчёт о тестах. Проверьте чистоту дерева и отсутствие закрытых данных. После изменения зависимостей запустите `cargo fetch --locked` и `node scripts/notices.mjs`.
2. Соберите APK и проверьте подпись, затем упакуйте один и тот же APK на обеих системах. Для Windows подготовьте архив лицензий командой из корня проекта.
3. Подготовьте исходные архивы сторонних инструментов и контрольные суммы. Имена и хеши зафиксированы в [release.mjs](../scripts/release.mjs).

```powershell
tar.exe -a -cf out/CleanTV-Licenses.zip LICENSE resources/licenses launcher/gradle/LICENSE launcher/gradle/NOTICE
gh release download 36.0.1 --repo meator/android-tools-static --pattern "android-tools-static-36.0.1-src*" --dir .local/sources
node scripts/release.mjs
```

4. Создайте черновик GitHub Release для тега версии. Загружайте только перечисленные в `SHA256SUMS` файлы и саму таблицу. Не загружайте каталог out целиком. Проверьте серверные хеши командой `node scripts/release.mjs --verify-github`. Перед публикацией сверьте тег с проверенным коммитом.
5. GitHub Actions выполняет тесты и автоматическую упаковку при изменении кода в main и в pull requests. Сборки CI содержат отладочный APK. Секреты подписи не передаются в CI. Для стабильного релиза сначала закройте аппаратные проверки на заявленной ревизии и задокументируйте ограничения. Версия 0.1.0 выпускается с пометкой prerelease.

## English

Install the tools above, use the locked dependency versions and build the frontend before testing the Rust workspace. Build both APK variants with the Gradle wrapper. Sign the release APK with your own external keystore, verify the certificate and place it in `out/CleanTV-Launcher.apk`. Run the platform packaging commands from the repository root. CI uses a debug APK and never receives production signing material. Use the same signed APK for both release packages. Verify the SHA-256 manifest and each uploaded release asset before publishing. See [test requirements](TESTING.md).
