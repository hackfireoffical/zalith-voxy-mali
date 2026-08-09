#!/usr/bin/env bash
# Repoint every Voxy storage config on the device at the `RocksDB` backend.
#
# Why this is needed
# ------------------
# Voxy writes a storage `config.json` the first time it sees a world, and the
# hardcoded default is CompressionAdaptor(ZSTD) -> RocksDB. On Android RocksDB
# has no natives, so `org.rocksdb.NativeLibraryLoader` throws, Voxy logs
# "Shutting down voxy instance", and the world load hangs -- a stuck loading bar
# in singleplayer, a stuck "saving world" when joining a server.
#
# RocksDB works on Android once the `rocksdb-native-plugin` APK is installed
# (findings.md section 11); it supplies the natives rocksdbjni's own jar lacks.
#
# NOTE: this script used to repoint configs at `Memory`, which was the stopgap
# before that plugin existed. Memory never evicts and exhausts vm.max_map_count
# after a minute or two of play (section 4.8), so it is now the thing to repair
# AWAY from, not towards. Running the old version of this script against a
# working world would have broken it.
#
# There are two config locations and BOTH matter:
#   singleplayer  saves/<world>/voxy/config.json
#   multiplayer   .voxy/saves/<server-host>/config.json
#
# This script is idempotent: it only rewrites files whose storage is not already
# RocksDB, so re-running it is free.
#
# NEW worlds no longer need this: voxy-android-compat 0.2.0 supplies the default
# (section 10). This is only for repairing worlds whose config.json was written
# earlier -- by Voxy's own RocksDB+ZSTD default, or by the Memory stopgap.
#
# Usage:
#   ./fix_voxy_storage.sh          # repair everything
#   ./fix_voxy_storage.sh --list   # show what is there, change nothing

set -uo pipefail
export PATH="$PATH:/home/alex/Android/Sdk/platform-tools"

PKG=com.movtery.zalithlauncher.v2
VER="/sdcard/Android/data/$PKG/files/.minecraft/versions/26.1.2 Fabric 0.19.2"

# Plain RocksDB, no compression adaptor: Voxy's ZSTD adaptor needs LWJGL natives
# that do not exist for Android, and RocksDB compresses internally anyway.
TARGET_BACKEND=RocksDB
TARGET_CONFIG='{
  "version": 1,
  "disabled": false,
  "sectionStorageConfig": {
    "TYPE": "Serializer",
    "storage": {
      "TYPE": "RocksDB"
    }
  }
}'

list_configs() {
  # Both roots; -maxdepth keeps this off the LOD data directories.
  adb shell "find '$VER/saves' -maxdepth 3 -name config.json -path '*/voxy/*' 2>/dev/null"
  adb shell "find '$VER/.voxy' -maxdepth 3 -name config.json 2>/dev/null"
}

mapfile -t CONFIGS < <(list_configs | tr -d '\r' | grep -v '^$')

if [ "${#CONFIGS[@]}" -eq 0 ]; then
  echo "No Voxy config.json found. Voxy writes one on first world join --"
  echo "join the world once, then re-run this."
  exit 0
fi

fixed=0; ok=0
for cfg in "${CONFIGS[@]}"; do
  current="$(adb shell "cat '$cfg'" 2>/dev/null | tr -d '\r')"
  backend="$(printf '%s' "$current" | grep -o '"TYPE": *"[A-Za-z]*"' | tail -1 | grep -o '"[A-Za-z]*"$' | tr -d '"')"

  if [ "${1:-}" = "--list" ]; then
    printf '%-12s %s\n' "${backend:-unknown}" "$cfg"
    continue
  fi

  if [ "$backend" = "$TARGET_BACKEND" ]; then
    printf 'ok      %s\n' "$cfg"; ok=$((ok+1)); continue
  fi

  # Keep a copy of whatever was there; this is the user's save data config.
  adb shell "cp '$cfg' '$cfg.bak'" 2>/dev/null
  tmp="$(mktemp)"; printf '%s\n' "$TARGET_CONFIG" > "$tmp"
  if adb push "$tmp" "$cfg" >/dev/null 2>&1; then
    printf 'FIXED   %s   (was %s, backup at .bak)\n' "$cfg" "${backend:-unknown}"
    fixed=$((fixed+1))
  else
    printf 'FAILED  %s\n' "$cfg"
  fi
  rm -f "$tmp"
done

[ "${1:-}" = "--list" ] && exit 0

echo
echo "$fixed repaired, $ok already correct."
[ "$fixed" -gt 0 ] && echo "Restart the game if it is running -- the config is read at world load."
exit 0
