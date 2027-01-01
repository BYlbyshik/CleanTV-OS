# CleanTV OS

[Русский](README.md) · [Downloads](https://github.com/BYlbyshik/CleanTV-OS/releases/tag/v0.1.0) · [Build guide](docs/BUILD.md) · [Recovery](docs/RECOVERY.md) · [Test report](docs/TESTING.md)

CleanTV OS combines a local desktop application, a command-line client and a native Android TV home screen. Studio and the CLI run on your computer. The launcher is the only CleanTV package installed on your TV. No CleanTV account, cloud service, advertising or analytics is involved.

**[CatTV 0.3.6](https://github.com/BYlbyshik/CleanTV-OS/releases/tag/launcher-v0.3.6)** is a separate preview for Android TV. Studio and CLI 0.1.0 still bundle the first launcher. A physical Xiaomi Mi TV 4A has yet to be verified. The image inspector and Fastboot inventory are read-only.

**[Install from an Android phone](https://github.com/BYlbyshik/CleanTV-OS/releases/download/installer-v0.1.0/CatTV-Installer-0.1.0.apk)** · [Instructions](phone/README.md#english). CatTV Installer verifies the signed launcher from GitHub and installs or updates it over local ADB with your confirmation. The phone app has no TV remote controls.

![CatTV home screen](docs/images/cattv.png)

**0.3.6** adds [Launch via ADB on Android 11](launcher/STARTUP.md#english) without overlay access. On MiTV-MSSP3 build `RTT2.211214.001.1065`, you can disable Xiaomi Statistic and Google Feedback separately and opt into [package checks at startup](launcher/BACKGROUND.md#startup-checks).

**0.3.5** introduces [Set up via ADB](launcher/ASSISTANT.md#english-summary). Review available Home, boot and device-specific package changes on the TV, deselect any step and confirm the rest together.

**0.3.4** adds [PatchWall and Xiaomi TV+ controls](launcher/BACKGROUND.md#english) on one MiTV-MSSP3 build, [quick return via ADB on Android 11](launcher/STARTUP.md#english) and a launch request as soon as Android reports boot completion.

**0.3.3** adds a [Home button fallback without accessibility](launcher/STARTUP.md#english) and [owner-approved controls for recommendations and analytics](launcher/BACKGROUND.md#english) on one MiTV-MSSP3 build.

0.3.2 identifies the current Home screen and adds [optional return to CatTV](launcher/STARTUP.md#english) on supported stock launchers. Enable it manually on the TV.

0.3.1 fixes Back navigation and the Android foreground check during cleanup. Auto setup now offers [Home assignment and optional boot launch](launcher/STARTUP.md), [process analysis](launcher/BACKGROUND.md) and [local diagnostics with TXT export](launcher/DIAGNOSTICS.md). AutoCare never disables system apps.

CatTV defaults to Beige, Caramel and the Quiet evening landscape. Select Dark and Mint under Personalise for the previous look. Open the gear icon to access [TV controls](launcher/CONTROLS.md) for available inputs, audio routing and TV settings. [Network isolation](launcher/PRIVACY.md) offers a device-local VPN sink with optional app exceptions. It does not forward data to any server. Some system traffic can remain outside the VPN. Disconnect all network links for full offline use.

## Setup on the TV alone

Hold OK on the gear for [Hidden features](launcher/CONTROLS.md#hidden-features). Test your remote and display, inspect video modes or export a local report.

Download `CatTV-0.3.6.apk`, verify SHA-256 and open it with your TV file manager. Allow that installation source temporarily if necessary. This APK can update the signed 0.1.0, 0.2.0, 0.3.0, 0.3.1, 0.3.2, 0.3.3, 0.3.4 or 0.3.5 release in place. Start CatTV, open **Auto setup → Startup and ADB → Choose Home app**, confirm CatTV and check the Home key. Keep the factory launcher enabled. Choose appearance and startup tab from the menu.

The [optional on-TV assistant](launcher/ASSISTANT.md) can adjust system animations and request background cleanup for selected apps. Its ADB client only connects to `127.0.0.1`. Home works offline with debugging disabled.

![Studio dashboard](docs/images/studio.png)

## Install

Choose the x64 Windows installer or the amd64 DEB for Ubuntu 24.04. The DEB includes both Studio and the CLI. Standalone Windows and Linux CLI executables and the signed APK are separate downloads. Check the SHA-256 digest against `SHA256SUMS` from the release. The Windows executable has no Authenticode signature.

- On Windows, run the setup executable. It includes the WebView2 offline installer. A vendor driver may still be required for USB.
- On Ubuntu, run `sudo apt install ./CleanTV-Studio-0.1.0-amd64.deb`. APT can install system GTK and WebKitGTK dependencies. Make a standalone Linux CLI download executable with `chmod +x cleantv-cli-linux-x86_64`.
- On the TV, Android 6.0 or later is required. Install the APK from Studio or use the standalone package. Android decides whether you can select a replacement HOME. Studio currently uses Russian labels. The launcher includes English and Russian.

## Connect and upgrade

1. Enable developer options and debugging on a TV you own or manage. Use a trusted private network or a supported USB connection. Approve only the intended computer on the TV.
2. Open **Подключение**. Select the matching serial, a discovered mDNS service, or enter an IP and port. For wireless debugging, pair with the temporary code and pairing port first, then connect to the normal service port. Port numbers may differ.
3. Check **Система** for the reported device, firmware, packages and capability warnings. Export a masked profile. Under **Резервные копии** you can optionally copy user APKs, accessible shared media and directly readable boot partitions.
4. Select **Модернизация** on the connected dashboard or use **Оптимизация** to choose a preset. Read the plan before applying. Studio captures a snapshot, optionally installs the bundled launcher, verifies each setting, probes Android services and compares two samples.
5. Launch CleanTV manually. Check the remote, app grid, TV inputs and settings before selecting a default home. Keep the factory launcher enabled. Turn debugging off when finished.

![Launcher favourites on a test emulator](docs/images/launcher.png)

Use the D-pad to move, OK to open an app and long OK to edit favourites, hide or move a tile. Press Back to cancel moving. Personalisation controls columns, tile height, theme, accent, wallpaper and animations. Input selection depends on the TV Input Framework and vendor handlers.

## Scope of this release

- ADB operations use a selected serial, timeouts and separate command arguments. Studio has interactive controls for apps, logs, screenshots, file transfer and shell commands. Use the CLI for an ongoing shell session.
- The inspector reports available processor, memory, display, codec, boot, process, network and package data. Missing metrics remain unknown. SQLite keeps a bounded local history. Two samples alone cannot prove a lasting improvement.
- Four profiles manage transition duration. Package classification is advisory. No system package is automatically disabled. Cache trimming is a separate irreversible request. App data is outside APK backups.
- Rollback covers the three animation scales and reinstalling a missing user APK when all saved splits pass integrity checks. Select the original HOME separately. Media can be copied back manually. No partition write or automatic OS restore is implemented.
- The firmware section identifies image headers, compares companion checksums, verifies optional detached Ed25519 signatures against an independently provisioned key and reads Fastboot variables on already connected devices. None of these checks permits writes.

## Privacy and development

The app bundles ADB, Fastboot and the signed launcher. It requires no Python, Java, Node.js or separate Android SDK at runtime. Discovery uses the local network. Profiles, logs, backups and screenshots can contain private information. Local storage is not encrypted by CleanTV. Review masked exports before sharing.

[Architecture](docs/ARCHITECTURE.md) · [CLI reference](docs/CLI.md) · [Developer instructions](docs/BUILD.md) · [Changelog](CHANGELOG.md). The project code is [GPL-3.0-only](LICENSE). Separate component notices are in [resources/licenses](resources/licenses) and [launcher/gradle](launcher/gradle). Corresponding third-party build sources are available from the [Android Tools release](https://github.com/meator/android-tools-static/releases/tag/36.0.1). No proprietary TV firmware or signing keys are included.
