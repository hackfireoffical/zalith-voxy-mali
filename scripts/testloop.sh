#!/usr/bin/env bash
# Automated configure -> launch -> observe loop for the Zalith/Voxy graphics work.
#
# Renderer and driver are set by writing the per-version config in shared
# storage (Version.getRenderer()/getDriver() prefer versionConfig over the
# global setting), so no UI navigation is needed. The game itself still has to
# be started by tapping Launch, which is the one fragile step.
#
# Usage:
#   scripts/testloop.sh set <rendererId> [driverId]   configure only
#   scripts/testloop.sh run [label]                   configure-free launch + observe
#   scripts/testloop.sh test <rendererId> [label]     set + run
#   scripts/testloop.sh logs                          re-pull logs from the last run
#
# Renderer ids are plugin package names, or the built-in UUID:
#   builtin   0fa435e2-46df-45c9-906c-b29606aaef00   (Kopper Zink, Mesa 23)
#   mesa26    com.movtery.zalithlauncher.renderer.kopperzink26
#   envtune   com.movtery.zalithlauncher.renderer.zinkenv
#   mobilegl  com.fcl.plugin.mobileglues
set -uo pipefail

export PATH="$PATH:/home/alex/Android/Sdk/platform-tools"
PKG=com.movtery.zalithlauncher.v2
BASE="/sdcard/Android/data/$PKG/files"
VER="$BASE/.minecraft/versions/26.1.2 Fabric 0.19.2"
CFG="$VER/ZalithLauncher/version.config"
# Default output lives at the repo root so runs survive the session that made
# them; an older default pointed into a /tmp session scratchpad that is long
# gone. Override with OUT= for a throwaway run. loop-out/ is gitignored.
OUT="${OUT:-$(dirname "$(readlink -f "$0")")/../loop-out}"
TURNIP=com.movtery.zalithlauncher.driver.turnip
LAUNCH_TAP="1616 979"   # Launch button, main screen, 1920x1080 landscape

mkdir -p "$OUT"

resolve() {  # friendly name -> id
  case "$1" in
    builtin)  echo "0fa435e2-46df-45c9-906c-b29606aaef00" ;;
    mesa26)   echo "com.movtery.zalithlauncher.renderer.kopperzink26" ;;
    envtune)  echo "com.movtery.zalithlauncher.renderer.zinkenv" ;;
    mobilegl) echo "com.fcl.plugin.mobileglues" ;;
    *)        echo "$1" ;;
  esac
}

cmd_set() {
  local rid drv
  rid="$(resolve "$1")"; drv="${2:-$TURNIP}"
  adb shell "cat '$CFG'" > "$OUT/version.config.bak" 2>/dev/null
  python3 - "$OUT/version.config.bak" "$rid" "$drv" > "$OUT/version.config.new" <<'PY'
import json, sys
cfg = json.load(open(sys.argv[1]))
cfg["renderer"], cfg["driver"] = sys.argv[2], sys.argv[3]
print(json.dumps(cfg, indent=2))
PY
  adb push "$OUT/version.config.new" "$CFG" >/dev/null 2>&1
  echo "configured: renderer=$rid driver=$drv"
}

cmd_run() {
  local label="${1:-run}" i act
  # The device dozing off silently breaks the whole loop: monkey still starts
  # the app but input taps go nowhere and the screenshot comes back black.
  adb shell svc power stayon usb >/dev/null 2>&1
  adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
  adb shell wm dismiss-keyguard >/dev/null 2>&1
  sleep 1
  adb shell am force-stop $PKG; sleep 2
  adb logcat -c
  adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  # wait for the launcher's main screen, then press Launch
  for i in $(seq 1 20); do
    sleep 2
    act=$(adb shell "dumpsys activity activities | grep -m1 topResumedActivity" 2>/dev/null)
    case "$act" in *MainActivity*) break ;; esac
  done
  sleep 2
  adb shell input tap $LAUNCH_TAP
  echo "launched; waiting for the game..."

  # poll until a GL context appears in the game log, or we give up
  for i in $(seq 1 45); do
    sleep 4
    if adb shell "cat '$VER/logs/latest.log'" 2>/dev/null | grep -q "OpenGL Version"; then
      echo "GL context up after ~$((i*4))s"; sleep 6; break
    fi
  done

  adb exec-out screencap -p > "$OUT/$label.png" 2>/dev/null
  cmd_logs "$label"
  # Guard against reporting a previous run's logs as if they were this one.
  if ! adb shell "cat '$VER/logs/latest.log'" 2>/dev/null | grep -q "OpenGL Version"; then
    echo "WARNING: no GL context in this run's log -- game may not have started"
  fi
  echo "screenshot: $OUT/$label.png"
}

cmd_logs() {
  local label="${1:-run}"
  adb shell "cat '$VER/logs/latest.log'"            > "$OUT/$label.game.log"  2>/dev/null
  adb shell "cat '$VER/ZalithLauncher/latest_game.log'" > "$OUT/$label.stdout.log" 2>/dev/null
  adb logcat -d                                      > "$OUT/$label.logcat.txt" 2>/dev/null
  echo "--- verdict ---"
  grep -aiE "OpenGL Version|OpenGL Renderer|Backend API" "$OUT/$label.game.log" 2>/dev/null | tail -3
  grep -aiE "VULKAN_PTR|ZINK:" "$OUT/$label.logcat.txt" 2>/dev/null | tail -3
  grep -acE "Game crashed" "$OUT/$label.stdout.log" 2>/dev/null | sed 's/^/crash markers: /'
}

case "${1:-}" in
  set)  shift; cmd_set "$@" ;;
  run)  shift; cmd_run "${1:-run}" ;;
  logs) shift; cmd_logs "${1:-run}" ;;
  test) shift; rid="$1"; shift; cmd_set "$rid"; cmd_run "${1:-$rid}" ;;
  *) sed -n '2,20p' "$0" ;;
esac
