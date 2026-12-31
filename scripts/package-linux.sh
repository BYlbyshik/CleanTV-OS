#!/usr/bin/env bash
# Build the studio and CLI against the host distribution's WebKitGTK.
set -euo pipefail
cd "$(dirname "$0")/.."
test -s out/CleanTV-Launcher.apk
test -s studio/frontend/dist/index.html
test -s tools/bin/linux/adb
version=$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -1)
test -n "$version"
cargo build --locked --release -p cleantv-studio -p cleantv-cli --features cleantv-studio/custom-protocol,cleantv-studio/bundled,cleantv-cli/bundled
bin="${CARGO_TARGET_DIR:-target}/release"
stage=$(mktemp -d)
mkdir -p "$stage/DEBIAN" "$stage/usr/bin" "$stage/usr/share/applications" "$stage/usr/share/doc/cleantv-studio" "$stage/usr/share/icons/hicolor/256x256/apps"
install -m 755 "$bin/cleantv-studio" "$bin/cleantv-cli" "$stage/usr/bin/"
install -m 644 studio/src-tauri/icons/128x128@2x.png "$stage/usr/share/icons/hicolor/256x256/apps/cleantv-studio.png"
install -m 644 LICENSE "$stage/usr/share/doc/cleantv-studio/copyright"
install -m 644 resources/licenses/*.txt "$stage/usr/share/doc/cleantv-studio/"
cat > "$stage/usr/share/applications/cleantv-studio.desktop" <<'DESKTOP'
[Desktop Entry]
Type=Application
Name=CleanTV Studio
Comment=Local Android TV diagnostics and tuning
Exec=cleantv-studio
Icon=cleantv-studio
Categories=Utility;System;
Terminal=false
DESKTOP
cat > "$stage/DEBIAN/control" <<CONTROL
Package: cleantv-studio
Version: $version
Section: utils
Priority: optional
Architecture: amd64
Maintainer: CleanTV OS <195301055+BYlbyshik@users.noreply.github.com>
Homepage: https://github.com/BYlbyshik/CleanTV-OS
Depends: libc6 (>= 2.39), libgtk-3-0t64, libwebkit2gtk-4.1-0, libxdo3, libgcc-s1, libstdc++6
Recommends: xdg-desktop-portal, xdg-utils
Description: CleanTV Studio and CLI for Android TV
 Inspect, back up and tune compatible Android TV devices locally.
CONTROL
chmod 755 "$stage"
deb="out/CleanTV-Studio-${version}-amd64.deb"
dpkg-deb --root-owner-group -Zxz -z6 --build "$stage" "$deb"
dpkg-deb --info "$deb"
install -m 755 "$bin/cleantv-cli" out/cleantv-cli-linux-x86_64
"$bin/cleantv-cli" --version
