# Open points

What is unfinished, unmeasured or uncertain. Nothing here blocks using the stack — it all works —
but each item is a real gap someone could close.

## Nothing has been profiled

**The biggest gap.** Every claim in this project is about correctness. There is not a single frame
rate measurement anywhere, and two load-bearing workarounds are known to cost performance:

- **`FD_GRALLOC_FORCE_LINEAR=1`** gives up UBWC compression on the presented surface, so every
  frame costs more memory bandwidth than it should.
- **`ZINK_DEBUG=norp`** disables renderpass tracking, an optimisation specifically for tile-based
  GPUs like Adreno, where knowing a renderpass's contents up front avoids needless tile loads and
  stores.

Neither cost is known. Measuring them would also say how urgent the two items below are.

## Replace the forced-linear gralloc workaround

`FD_GRALLOC_FORCE_LINEAR` exists because Mesa cannot see the real buffer modifier: both builds use
`-Dandroid-stub=true -Dplatform-sdk-version=30`, which compiles out **both** gralloc metadata
backends, leaving a hardcoded heuristic that does not match on this device.

The proper fix is to build with `u_gralloc_imapper5`: `-Dandroid-stub=false` and
`-Dplatform-sdk-version=35` so `dep_android_ui` resolves. The obstacle is that the NDK does not ship
`libui` — which is why the stub was used. Options: stub `libui` with the handful of symbols the
backend needs, or extract it from a device or AAR, as was already done for `libcutils`.

## The Zink renderpass crash is worked around, not fixed

`ZINK_DEBUG=norp` avoids a crash in `threaded_context_get_renderpass_info` rather than fixing it.
The bug is in Mesa 25.0.7's threaded-context renderpass parsing and may well be fixed upstream — but
the GL side is pinned to the 25.0.7 fork, so picking up a fix means either backporting it or moving
the fork forward, neither of which is small.

## Storage

- Voxy's LOD database grows around **500 MB/min** while Voxy World Gen V2 pre-generates. Expected —
  it is the data that used to sit in RAM — but unbounded until generation finishes.
- **Whether RocksDB compression is actually enabled has never been checked.** Voxy's backend
  references both `NO_COMPRESSION` and `ZSTD_COMPRESSION` and which one it selects here was not
  verified. This is the obvious first lever if the growth rate becomes a problem, and it is a
  five-minute check.

## Diagnostics are in place but the collector is not fully tested

`scripts/collect-diagnostics.sh` was written against this project's own failure history and its
redaction is verified against a real `hs_err` log, but it has **never been run end to end** — the
device was disconnected when it was written. First real bug report will exercise it. Its
instance auto-detection (newest directory under `versions/`) is the part most likely to be wrong on
someone else's setup.

## Only one device has ever run this

Adreno 830 on Android 15, one handheld. Other Adreno 7xx/8xx parts are plausible but unproven — and
the gralloc fix in particular is specific to how *this* device's gralloc reports buffer layout, so
it is exactly the kind of thing that differs elsewhere. `docs/devices.md` has the probe results, but
probe-green only proves offscreen rendering works; it says nothing about presentation, which is
where the hardest bug was.

## RocksDB version skew

The shipped natives are RocksDB **10.4.2**; Voxy bundles the **10.2.1** Java side. Verified by
diffing declared native methods against exported symbols: 1522 declared, 12 absent, none of them
among the 37 entry points Voxy calls. The residual risk is a changed *signature* on a
non-overloaded method, which a symbol-name check cannot see. It would fail loudly on first call
rather than corrupt data.

## Upstream reports — all unwritten

Six, all with solid reproductions. This is the highest-value unglamorous work left, since it is the
only way any of this stops being a local workaround.

| Project | Bug |
|---|---|
| Voxy | `ThreadUtils.<clinit>` catches `Exception` but LWJGL throws `UnsatisfiedLinkError` — breaks on every Bionic and musl system, not just Android. One-word fix |
| Voxy | `MemoryBuffer` never checks `MemoryUtil.nmemAlloc` for NULL, turning an out-of-memory into an unattributable `SIGSEGV` in `memcpy` instead of an `OutOfMemoryError` naming Voxy |
| Voxy | One `mmap` per LOD section, at 65,840 bytes — just over the 64 KiB threshold above which Android's scudo gives every allocation its own mapping |
| Mesa | `u_gralloc_fallback`'s freedreno `'gmsm'` heuristic silently mismatches on a8xx/QtiMapper5 and yields `MOD_INVALID` with no diagnostic. A warning there would have saved days |
| Zalith | `load_vulkan()` accepts a Turnip that enumerates zero devices, then Zink segfaults; and `vulkan_check` is compiled without `ADRENO_POSSIBLE`, so it probes the *system* driver instead |
| Qualcomm | `libllvm-qgl.so` segfaults compiling Voxy's MDIC shader. Needs a minimal SPIR-V repro cut down from Voxy's shader first |

⚠️ **Do not file the Turnip a8xx WSI tiling report.** An earlier draft of this project blamed
Turnip for the scrambled image; that attribution was wrong and the cause was local build
configuration. [upstream-bugs.md](upstream-bugs.md) carries the retraction notice.

## Loose ends

- `ZalithLauncher2/ZalithLauncher/src/main/jniLibs/arm64-v8a/libvulkan_freedreno_v26.so` is a 16 MB
  A/B test artifact, superseded by the driver plugin, and can be deleted.
- The launcher changes live only as `patches/zalith-launcher-glprobe.diff`; they have never been
  committed to a branch or offered upstream.
- `scripts/` hardcode paths for one machine and one instance name. They are development tools, not
  products.
- The stack needs four installed APKs plus two mods. That is a lot of moving parts to reproduce, and
  only this documentation ties them together.
