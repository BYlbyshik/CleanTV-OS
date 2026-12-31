## CleanTV OS 0.1.0

Первый предварительный выпуск для модернизации Android TV без замены штатной прошивки. Включает CleanTV Studio для Windows x64 и Ubuntu 24.04 amd64, две консольные сборки и подписанный CleanTV Launcher для Android 6.0+.

- В установщики и CLI встроены ADB, Fastboot и подписанный APK. Пользователю Studio не требуется отдельно скачивать лаунчер.
- Сохраните резервную копию, проверьте план и испытайте переключение HOME вручную. Не отключайте заводской лаунчер.
- Запись образов недоступна. Проверка на физическом Xiaomi Mi TV 4A и подтверждение целевых характеристик остаются открытыми.
- Сверьте SHA-256 по файлу `SHA256SUMS`. APK подписан. Windows EXE не имеет подписи Authenticode.

[Установка](https://github.com/BYlbyshik/CleanTV-OS/blob/v0.1.0/docs/USER.md) · [Восстановление](https://github.com/BYlbyshik/CleanTV-OS/blob/v0.1.0/docs/RECOVERY.md) · [Отчёт о тестах](https://github.com/BYlbyshik/CleanTV-OS/blob/v0.1.0/docs/TESTING.md)

## English

Prerelease for local Android TV diagnostics, reversible animation settings, backups and a native launcher. The bundled launcher was tested on an Android 15 emulator. No physical Mi TV 4A revision is verified. Firmware inspection is read-only. Keep the factory HOME enabled. The APK is signed and the Windows binaries have no Authenticode signature.

See [English installation instructions](https://github.com/BYlbyshik/CleanTV-OS/blob/v0.1.0/README.en.md). The two android-tools-static source archives and license bundle accompany the included third-party software. End users can install Studio without downloading these archives.
