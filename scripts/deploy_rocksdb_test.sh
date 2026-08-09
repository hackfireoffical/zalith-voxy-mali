#!/usr/bin/env bash
# Deploy the RocksDB storage stack and check it actually loaded.
#
#   1. installs rocksdb-native-plugin (the Android RocksDB natives)
#   2. pushes voxy-android-compat (whose default storage config is now RocksDB)
#   3. clears one world's voxy/config.json so the new default is exercised
#   4. reports what to look for
#
# It does NOT launch the game: entering a world is the one step testloop.sh
# cannot do reliably. Run `../scripts/testloop.sh run rocksdb` afterwards, enter a world,
# then re-run this script with --check.
#
# Usage:
#   ./deploy_rocksdb_test.sh          deploy
#   ./deploy_rocksdb_test.sh --check  verdict only, after a run

set -uo pipefail
export PATH="$PATH:/home/alex/Android/Sdk/platform-tools"

ROOT="$(dirname "$(readlink -f "$0")")/.."
PKG=com.movtery.zalithlauncher.v2
VER="/sdcard/Android/data/$PKG/files/.minecraft/versions/26.1.2 Fabric 0.19.2"
MODS="$VER/mods"
WORLD="New World (1)"

PLUGIN_APK="$ROOT/rocksdb-native-plugin/app/build/outputs/apk/debug/app-debug.apk"
MOD_JAR="$ROOT/voxy-android-compat/build/libs/voxy-android-compat-0.2.0.jar"

check() {
  echo "=== did RocksDB's own loader find the library? ==="
  # The jar-extraction fallback is the failure path; seeing it means java.library.path lost.
  if adb shell "grep -ac 'not found inside JAR' '$VER/logs/latest.log'" 2>/dev/null | grep -qv '^0'; then
    echo "  FAIL: still falling back to the jar -- nativeLibraryDir is not on java.library.path"
  else
    echo "  ok: no jar-fallback error"
  fi

  echo "=== did the linker resolve the sibling libraries? ==="
  adb shell "grep -aiE 'dlopen|UnsatisfiedLinkError' '$VER/logs/latest.log' | grep -iE 'rocksdb|c\+\+_shared|snappy|lz4|bz2|zstd' | head -5" 2>/dev/null \
    || echo "  (none)"

  echo "=== what storage config did Voxy write? ==="
  adb shell "cat '$VER/saves/$WORLD/voxy/config.json'" 2>/dev/null | tr -d '\r' | grep -E '"TYPE"' || echo "  (no config yet)"

  echo "=== is anything actually being persisted? ==="
  adb shell "du -sh '$VER/saves/$WORLD/voxy' 2>/dev/null" || echo "  (no voxy dir)"

  echo "=== voxy state ==="
  adb shell "grep -aE 'Voxy render system created|Shutting down voxy' '$VER/logs/latest.log' | tail -3" 2>/dev/null

  echo "=== mapping pressure (the thing that used to kill it) ==="
  # Live count if running; otherwise whatever the last crash recorded.
  local pid
  pid="$(adb shell "pidof $PKG:game" 2>/dev/null | tr -d '\r')"
  if [ -n "$pid" ]; then
    echo "  live mappings: $(adb shell "wc -l < /proc/$pid/maps" 2>/dev/null | tr -d '\r')  (ceiling 65530)"
  else
    echo "  game not running; newest hs_err:"
    adb shell "ls -t '$VER'/hs_err_pid*.log 2>/dev/null | head -1" | tr -d '\r' | while read -r f; do
      [ -n "$f" ] && adb shell "grep -a 'Total number of mappings' '$f'"
    done
  fi
}

require_device() {
  # Without this the whole script "succeeds" against nothing, which is exactly the
  # kind of false pass this project has been bitten by before.
  if ! adb get-state >/dev/null 2>&1; then
    echo "no device attached (adb get-state failed). Plug the device in and retry." >&2
    exit 1
  fi
}

require_device

if [ "${1:-}" = "--check" ]; then check; exit 0; fi

[ -f "$PLUGIN_APK" ] || { echo "missing $PLUGIN_APK -- build it first"; exit 1; }
[ -f "$MOD_JAR" ]   || { echo "missing $MOD_JAR -- build it first"; exit 1; }

adb shell am force-stop $PKG; sleep 2

echo "installing rocksdb-native-plugin..."
adb install -r "$PLUGIN_APK" 2>&1 | tail -1

echo "pushing voxy-android-compat..."
adb shell "rm -f '$MODS'/voxy-android-compat-*.jar"
adb push "$MOD_JAR" "$MODS/$(basename "$MOD_JAR")" >/dev/null 2>&1 && echo "  ok"

echo "clearing storage config for: $WORLD"
adb shell "rm -rf '$VER/saves/$WORLD/voxy'"

echo
echo "deployed. now:  scripts/testloop.sh run rocksdb   then enter the world, fly a few minutes,"
echo "then:           scripts/deploy_rocksdb_test.sh --check"
