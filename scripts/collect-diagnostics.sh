#!/usr/bin/env bash
# Collect everything needed to diagnose a problem, into one redacted zip.
#
# MAINTAINER TOOL. It needs adb and a PC, so it is not what you ask a tester to
# run -- point them at the launcher's "Share Logs" button on the crash screen
# instead, which needs neither and shares files that carry no credentials.
#
# Usage:
#   ./collect-diagnostics.sh                 # auto-detect the instance
#   ./collect-diagnostics.sh "26.1.2 Fabric 0.19.2"
#   PKG=com.movtery.zalithlauncher.v2 ./collect-diagnostics.sh
#
# Needs adb, and USB debugging enabled on the device.
#
# ---------------------------------------------------------------------------
# REDACTION -- read this before sharing anything.
#
# The JVM's hs_err crash logs embed the full game command line, which contains
# a LIVE Minecraft access token, plus your username, UUID and XUID:
#
#     --username <name> --uuid <id> --accessToken eyJ... --xuid <id>
#
# An access token is a credential: anyone who has it can act as your account
# until it expires. This script strips those before they reach the zip. It also
# strips the /data/app/~~<random>== install paths, which are per-install
# identifiers rather than secrets but are noise.
#
# The redaction is a safety net, not a guarantee. Skim the files before
# attaching them to a public issue.
# ---------------------------------------------------------------------------

set -uo pipefail
export PATH="$PATH:$HOME/Android/Sdk/platform-tools"

PKG="${PKG:-com.movtery.zalithlauncher.v2}"
BASE="/sdcard/Android/data/$PKG/files"
OUT="voxy-diagnostics-$(date +%Y%m%d-%H%M%S)"

if ! adb get-state >/dev/null 2>&1; then
  echo "No device. Enable USB debugging and check 'adb devices'." >&2
  exit 1
fi

# ---- locate the instance -------------------------------------------------
VERSION="${1:-}"
if [ -z "$VERSION" ]; then
  # Most recently modified version directory is almost always the one that ran.
  VERSION="$(adb shell "ls -t '$BASE/.minecraft/versions' 2>/dev/null | head -1" | tr -d '\r')"
fi
VER="$BASE/.minecraft/versions/$VERSION"
if [ -z "$VERSION" ] || ! adb shell "[ -d '$VER' ]" 2>/dev/null; then
  echo "Could not find an instance under $BASE/.minecraft/versions" >&2
  echo "Pass the name explicitly, e.g.: $0 \"26.1.2 Fabric 0.19.2\"" >&2
  exit 1
fi
echo "instance: $VERSION"

mkdir -p "$OUT"

redact() {
  # Order matters: token first (longest), then the shorter identifiers.
  sed -E \
    -e 's/(--accessToken[[:space:]]+)[A-Za-z0-9._-]+/\1<REDACTED-TOKEN>/g' \
    -e 's/(--uuid[[:space:]]+)[A-Za-z0-9-]+/\1<REDACTED-UUID>/g' \
    -e 's/(--username[[:space:]]+)[^[:space:]]+/\1<REDACTED-USERNAME>/g' \
    -e 's/(--xuid[[:space:]]+)[0-9]+/\1<REDACTED-XUID>/g' \
    -e 's/(--clientId[[:space:]]+)[^[:space:]]+/\1<REDACTED-CLIENTID>/g' \
    -e 's/(accessToken"?[[:space:]]*[:=][[:space:]]*"?)[A-Za-z0-9._-]{20,}/\1<REDACTED-TOKEN>/g' \
    -e 's#(/data/app/~~)[A-Za-z0-9_=-]+#\1<REDACTED>#g' \
    -e 's#(/data/app/[^/]*-)[A-Za-z0-9_=-]{20,}#\1<REDACTED>#g'
}

pull() {  # pull() <device-path> <local-name>
  adb shell "cat '$1'" 2>/dev/null | tr -d '\r' | redact > "$OUT/$2"
  [ -s "$OUT/$2" ] || rm -f "$OUT/$2"
}

# ---- device ---------------------------------------------------------------
echo "collecting device info..."
{
  echo "# Device"
  for p in ro.product.model ro.product.manufacturer ro.board.platform \
           ro.soc.model ro.build.version.release ro.build.version.sdk \
           ro.hardware.vulkan ro.hardware.egl; do
    printf '%-32s %s\n' "$p" "$(adb shell getprop $p 2>/dev/null | tr -d '\r')"
  done
  echo
  echo "# GPU (from SurfaceFlinger)"
  adb shell "dumpsys SurfaceFlinger 2>/dev/null | grep -iE 'GLES:|Vulkan' | head -3" | tr -d '\r'
  echo
  echo "# Kernel mapping limit (relevant to the storage-backend crash)"
  printf 'vm.max_map_count                 %s\n' "$(adb shell cat /proc/sys/vm/max_map_count 2>/dev/null | tr -d '\r')"
  echo
  echo "# Free space"
  adb shell "df -h /sdcard | tail -1" | tr -d '\r'
} > "$OUT/device.txt"

# ---- installed pieces -----------------------------------------------------
echo "collecting installed packages..."
{
  echo "# Launcher and plugin packages"
  for pkg in "$PKG" \
             com.movtery.zalithlauncher.driver.turnip \
             com.movtery.zalithlauncher.renderer.kopperzink26 \
             com.movtery.zalithlauncher.nativeplugin.rocksdb \
             com.movtery.zalithlauncher.renderer.zinkenv; do
    v="$(adb shell "dumpsys package $pkg 2>/dev/null | grep -m1 versionName" | tr -d '\r' | sed 's/^ *//')"
    if [ -n "$v" ]; then printf '%-58s %s\n' "$pkg" "$v"
    else                 printf '%-58s NOT INSTALLED\n' "$pkg"; fi
  done
  echo
  echo "# Any other Zalith plugins present"
  adb shell "pm list packages 2>/dev/null | grep -iE 'zalith|fcl|pojav|nativeplugin'" | tr -d '\r'
} > "$OUT/packages.txt"

# ---- instance configuration ----------------------------------------------
echo "collecting instance config..."
pull "$VER/ZalithLauncher/version.config" "version.config"
pull "$VER/config/voxy-config.json"       "voxy-config.json"
pull "$VER/config/iris.properties"        "iris.properties"

{
  echo "# instance: $VERSION"
  echo
  echo "# Mods (active)"
  adb shell "ls '$VER/mods' 2>/dev/null" | tr -d '\r' | grep -v '\.disabled$'
  echo
  echo "# Voxy storage backend per world/server"
  for root in "$VER/saves" "$VER/.voxy"; do
    adb shell "find '$root' -maxdepth 3 -name config.json 2>/dev/null" | tr -d '\r' | while read -r cfg; do
      [ -n "$cfg" ] || continue
      b="$(adb shell "cat '$cfg'" 2>/dev/null | tr -d '\r' | grep -o '\"TYPE\": *\"[A-Za-z]*\"' | tail -1)"
      printf '  %-14s %s\n' "${b:-unknown}" "$cfg"
    done
  done
  echo
  echo "# Shaderpacks, and whether they support Voxy"
  adb shell "ls '$VER/shaderpacks' 2>/dev/null" | tr -d '\r' | while read -r sp; do
    [ -n "$sp" ] || continue
    n="$(adb shell "unzip -l '$VER/shaderpacks/$sp' 2>/dev/null | grep -ic voxy" | tr -d '\r')"
    printf '  %-52s voxy files: %s\n' "$sp" "${n:-?}"
  done
} > "$OUT/instance.txt"

# ---- logs -----------------------------------------------------------------
echo "collecting logs..."
pull "$VER/logs/latest.log"                    "game-latest.log"
pull "$VER/ZalithLauncher/latest_game.log"     "launcher-stdout.log"

newest="$(adb shell "ls -t '$VER'/hs_err_pid*.log 2>/dev/null | head -1" | tr -d '\r')"
[ -n "$newest" ] && { echo "  hs_err: $(basename "$newest")"; pull "$newest" "hs_err.log"; }

newest_cr="$(adb shell "ls -t '$VER/crash-reports'/*.txt 2>/dev/null | head -1" | tr -d '\r')"
[ -n "$newest_cr" ] && { echo "  crash-report: $(basename "$newest_cr")"; pull "$newest_cr" "crash-report.txt"; }

adb logcat -d 2>/dev/null | tr -d '\r' | redact > "$OUT/logcat.txt"

# The lines that decided almost every diagnosis in this project's history.
{
  echo "# Graphics stack"
  grep -aE "OpenGL Renderer|OpenGL Version|Backend API" "$OUT/game-latest.log" 2>/dev/null | tail -3
  echo
  echo "# Voxy"
  grep -aE "Voxy render system created|Shutting down voxy" "$OUT/game-latest.log" 2>/dev/null | tail -3
  echo
  echo "# Known failure signatures"
  grep -aE "not found inside JAR|UnsatisfiedLinkError|GL_OUT_OF_MEMORY|Mod resolution failed" \
       "$OUT/game-latest.log" 2>/dev/null | head -5
  grep -aE "Scudo ERROR|Out of memory|lowmemorykiller" "$OUT/logcat.txt" 2>/dev/null | head -3
  echo
  echo "# Native crash frame, if any"
  grep -aE "^# +C +\[|Problematic frame|^# +SIG|Total number of mappings" "$OUT/hs_err.log" 2>/dev/null | head -5
} > "$OUT/SUMMARY.txt"

# ---- verify redaction actually worked -------------------------------------
if grep -rqE "accessToken[[:space:]]+eyJ|--xuid [0-9]{6}" "$OUT" 2>/dev/null; then
  echo
  echo "!! WARNING: something that looks like a token survived redaction." >&2
  echo "!! Do NOT upload this. Please open an issue about it instead." >&2
  exit 2
fi

zip -qr "$OUT.zip" "$OUT" && rm -rf "$OUT"

echo
echo "=== summary ==="
unzip -p "$OUT.zip" "$OUT/SUMMARY.txt" 2>/dev/null | sed 's/^/  /'
echo
echo "written: $OUT.zip   (credentials redacted; skim before sharing)"
