#!/usr/bin/env bash
# Verify the actual payload without modifying system packages. Starts the local ADB server.
set -euo pipefail
cd "$(dirname "$0")/.."
dest=$(mktemp -d)
export XDG_DATA_HOME="$dest/data"
dpkg-deb -x "$1" "$dest"
"$dest/usr/bin/cleantv-cli" --version
"$dest/usr/bin/cleantv-cli" status
cmp "$XDG_DATA_HOME/cleantvstudio/tools/0.1.0/CleanTV-Launcher.apk" out/CleanTV-Launcher.apk
echo 'Embedded launcher matched'
ldd "$dest/usr/bin/cleantv-studio" > "$dest/ldd.txt"
if grep 'not found' "$dest/ldd.txt"; then exit 1; fi
echo 'All GUI libraries found'
"$dest/usr/bin/cleantv-cli" fastboot
