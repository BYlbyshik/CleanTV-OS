#!/usr/bin/env bash
# Launch only the packaged binary in an isolated X server. No local desktop inputs.
set -euo pipefail
cd "$(dirname "$0")/.."
dest=$(mktemp -d)
dpkg-deb -x "$1" "$dest"
export XDG_DATA_HOME="$dest/data" XDG_CONFIG_HOME="$dest/config" XDG_CACHE_HOME="$dest/cache"
export GDK_BACKEND=x11 LIBGL_ALWAYS_SOFTWARE=1
xvfb-run -a -s '-screen 0 1440x900x24' dbus-run-session -- bash -ec '
 "$1/usr/bin/cleantv-studio" > "$1/gui.log" 2>&1 &
 pid=$!
 trap "kill $pid 2>/dev/null || true" EXIT
 for try in {1..25}; do
   if xwininfo -root -tree | grep "CleanTV Studio" | grep -Eq "[0-9]{3,4}x[0-9]{3,4}"; then
      sleep 3
      kill -0 "$pid"
      xwininfo -root -tree | grep "CleanTV Studio"
      cat "$1/gui.log"
      exit 0
   fi
   if ! kill -0 "$pid"; then break; fi
   sleep 1
 done
 cat "$1/gui.log"
 exit 1
' _ "$dest"
