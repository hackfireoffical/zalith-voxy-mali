#!/usr/bin/env bash
# Move the Mesa-derived native libraries in and out of a GitHub release.
#
# Why this exists
# ---------------
# The Turnip and Kopper Zink libraries are ~35 MB of binary built from Mesa
# (docs/building.md). They are not in git -- git is the wrong medium for that --
# but CI needs them to package the two Mesa plugin APKs, and so does anyone who
# wants to build the APKs without building Mesa first.
#
# So they live as assets on a single, permanently-updated GitHub release tagged
# `prebuilt-libs`, separate from versioned product releases. Mesa changes rarely;
# republishing is a maintainer task done only when Mesa is rebuilt.
#
# The RocksDB libraries are NOT here -- those come from Maven, see
# scripts/fetch-rocksdb-libs.sh.
#
# Usage:
#   ./prebuilt-libs.sh fetch      # download into the plugin jniLibs dirs (CI + contributors)
#   ./prebuilt-libs.sh publish    # upload what is currently on disk (maintainer only)
#   ./prebuilt-libs.sh check      # report what is present locally

set -euo pipefail

REPO="${REPO:-LXK-98/zalith-voxy}"
TAG="prebuilt-libs"
ROOT="$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)"

TURNIP_DIR="$ROOT/turnip-plugin/app/src/main/jniLibs/arm64-v8a"
ZINK_DIR="$ROOT/kopper-zink26-plugin/app/src/main/jniLibs/arm64-v8a"

TURNIP_LIBS=(libvulkan_freedreno.so)
ZINK_LIBS=(libEGL_mesa.so libgallium_dri.so libglxshim.so libcutils.so libhardware.so)

have_all() {  # have_all <dir> <libs...>
  local dir="$1"; shift
  for l in "$@"; do [ -s "$dir/$l" ] || return 1; done
  return 0
}

cmd_check() {
  local ok=0
  if have_all "$TURNIP_DIR" "${TURNIP_LIBS[@]}"; then echo "turnip       present"; else echo "turnip       MISSING"; ok=1; fi
  if have_all "$ZINK_DIR"   "${ZINK_LIBS[@]}";   then echo "kopper-zink  present"; else echo "kopper-zink  MISSING"; ok=1; fi
  return $ok
}

cmd_publish() {
  cmd_check || { echo "Refusing to publish: build the libraries first (docs/building.md)." >&2; exit 1; }
  local tmp; tmp="$(mktemp -d)"
  # Mesa is MIT, and the licence has to travel with the binaries -- these
  # tarballs are published, so a pointer elsewhere is not good enough.
  local stage="$tmp/stage"; mkdir -p "$stage/turnip" "$stage/zink"
  for l in "${TURNIP_LIBS[@]}"; do cp "$TURNIP_DIR/$l" "$stage/turnip/"; done
  for l in "${ZINK_LIBS[@]}";   do cp "$ZINK_DIR/$l"   "$stage/zink/";   done
  cp "$ROOT/licenses/MIT-Mesa.txt" "$stage/turnip/LICENSE-Mesa.txt"
  cp "$ROOT/licenses/MIT-Mesa.txt" "$stage/zink/LICENSE-Mesa.txt"
  cat > "$stage/turnip/README.txt" <<'EOF'
Mesa Turnip (Vulkan driver for Adreno), built for Android arm64-v8a.

Built from upstream Mesa with patches/mesa-26.1.6-gralloc-force-linear.diff.
Licence: MIT, see LICENSE-Mesa.txt. Individual Mesa files may carry other
licences; consult each source file's SPDX identifier upstream.

Source and build instructions: https://github.com/LXK-98/zalith-voxy
EOF
  cat > "$stage/zink/README.txt" <<'EOF'
Mesa Kopper Zink (desktop OpenGL over Vulkan), built for Android arm64-v8a.

Built from the AngelAuraMC / Swung0x48 Mesa fork, branch 25.0-kopper-android,
with patches/mesa-fork-25.0-my-patches.diff. RUNPATH set to $ORIGIN.
libhardware.so is NOT Mesa: it is a stub built from patches/hardware_stub.c.
Licence: MIT, see LICENSE-Mesa.txt.

Source and build instructions: https://github.com/LXK-98/zalith-voxy
EOF
  tar -czf "$tmp/turnip-arm64-v8a.tar.gz"      -C "$stage/turnip" .
  tar -czf "$tmp/kopper-zink-arm64-v8a.tar.gz" -C "$stage/zink"   .
  ( cd "$tmp" && sha256sum ./*.tar.gz > SHA256SUMS )

  if ! gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
    gh release create "$TAG" --repo "$REPO" --title "Prebuilt Mesa libraries" --notes \
"Mesa-derived native libraries for the Turnip and Kopper Zink plugin APKs, arm64-v8a.

Not a product release -- these are build inputs, refreshed only when Mesa is
rebuilt. Fetch them with \`scripts/prebuilt-libs.sh fetch\`.

Built per docs/building.md. Mesa is MIT; see each APK's
assets/THIRD-PARTY-NOTICES.txt for the full terms."
  fi
  gh release upload "$TAG" --repo "$REPO" --clobber "$tmp"/*.tar.gz "$tmp/SHA256SUMS"
  rm -rf "$tmp"
  echo "published to $REPO release '$TAG'"
}

cmd_fetch() {
  local tmp; tmp="$(mktemp -d)"
  echo "fetching prebuilt Mesa libraries from $REPO ($TAG)..."
  gh release download "$TAG" --repo "$REPO" --dir "$tmp" --clobber \
     --pattern '*.tar.gz' --pattern 'SHA256SUMS'
  ( cd "$tmp" && sha256sum -c SHA256SUMS ) || { echo "checksum mismatch" >&2; exit 1; }
  mkdir -p "$TURNIP_DIR" "$ZINK_DIR"
  # Unpack to a staging dir and copy only the libraries across: the tarballs
  # also carry LICENSE/README text for whoever downloads them directly, and
  # those must not end up in jniLibs, which is an APK packaging input.
  mkdir -p "$tmp/x/turnip" "$tmp/x/zink"
  tar -xzf "$tmp/turnip-arm64-v8a.tar.gz"      -C "$tmp/x/turnip"
  tar -xzf "$tmp/kopper-zink-arm64-v8a.tar.gz" -C "$tmp/x/zink"
  for l in "${TURNIP_LIBS[@]}"; do cp "$tmp/x/turnip/$l" "$TURNIP_DIR/"; done
  for l in "${ZINK_LIBS[@]}";   do cp "$tmp/x/zink/$l"   "$ZINK_DIR/";   done
  rm -rf "$tmp"
  cmd_check
}

case "${1:-}" in
  fetch)   cmd_fetch ;;
  publish) cmd_publish ;;
  check)   cmd_check ;;
  *) sed -n '2,25p' "$0"; exit 1 ;;
esac
