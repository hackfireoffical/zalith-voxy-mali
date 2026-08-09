# Findings — how each blocker was diagnosed and fixed

The evidence behind this project. Nine blockers stood between a stock Android device and Voxy
rendering; this is what each one actually was, how it was pinned down, and why the fix is the fix.

**For setup, read the [top-level README](../README.md) instead.** For how the pieces fit together,
[architecture.md](architecture.md). This document is the reference for *why* — reach for it when
something here looks arbitrary, or before changing anything load-bearing.

**Measured on:** AYN Odin 3 — Snapdragon 8 Elite (SM8750), **Adreno 830**, Android 15 (API 35),
Minecraft 26.1.2 + Fabric 0.19.2, Zalith Launcher 2 v2.4.10.

Two sections carry **corrections**, kept in place rather than edited away because the reasoning that
produced them is the part worth not repeating:

- **§4.2** blamed Turnip for a scrambled image. Wrong — it was this project's own Mesa build flags
  (§4.5). A single-variable swap test isolated the right symptom and still pointed at the wrong
  culprit, because swapping the driver also swapped which WSI decided the buffer layout.
- **§4.8** first blamed a 9 GB heap for starving native memory. Wrong — the process was running out
  of *memory mappings*, not memory, with gigabytes free.

Section numbering starts at 4 and is **deliberately frozen** — these numbers are referenced from
the README, `architecture.md` and `open-points.md`, so renumbering would silently break every
cross-reference.

---

## 4. Blockers found and fixed (in the order they appeared)

### 4.1 Voxy crashes on Android: `catch (Exception)` vs `UnsatisfiedLinkError`

`ThreadUtils.<clinit>` does `APIUtil.apiCreateLibrary("libc.so.6")` — the **glibc** soname, which
does not exist on Bionic. Voxy *intends* to tolerate the failure (it logs and sets
`schedSetaffinity = 0`) but guards with `catch (Exception)`, while LWJGL throws
`UnsatisfiedLinkError` (an **`Error`**). The error escapes the static initialiser and kills the game.

**Upstream bug. Breaks Voxy on every Bionic and musl system.** One-word fix: catch `Throwable`.

✅ **Superseded by `voxy-android-compat` (§10).** The mod's `ThreadUtilsMixin` redirects the failing
call and rethrows it as an unchecked `Exception`, so Voxy's own handler runs. The **unpatched**
Voxy release is now what runs on the device. Everything below is kept because the patched jar is
still a useful fallback, and because the analysis is what the upstream report is built on.

Worked around at the time by patching the jar directly — a script repointed the `<clinit>`
exception-table entry **and** the matching `StackMapTable` frame from `java/lang/Exception` to
`java/lang/Throwable`. Both edits are required — changing only the exception table yields
`VerifyError: Stack map does not match the one at exception handler 104` at class load.
Verified against the real Java 25 verifier (a deliberately-broken build reproduces the device
failure exactly; the shipped build passes).

That produced a patched jar. **Neither the script nor the patched jar is in this repository**:
Voxy is All-Rights-Reserved, so a modified copy must not be redistributed, and the mixin in §10
replaces the approach entirely. The analysis is kept because it is the basis of the upstream report.

### 4.2 Turnip presents a tiled image on Adreno 830

The scrambling that dominated this session. Measured signature: **64×16 pixel blocks** — at 4 B/px
that is 256 B × 16 lines, Adreno's tiled layout, being scanned out as linear.

The decisive experiment: **same GL stack, only the Vulkan driver swapped.**

| Vulkan driver | GL | Result |
|---|---|---|
| Turnip 26.1.6 | 4.6 | 64×16 tiling — shredded |
| Qualcomm proprietary | 4.6 | **correct** |

Invariant across three GL-side versions (Mesa 23.0.4 fork, 25.0.7 fork, 26.1.6 vanilla) and every
`TU_DEBUG` flag tried (`noubwc`, `sysmem`, `nolrz`, combinations). `noubwc` removes the *compression*
layer (colours become correct) but not the tiling.

~~**Upstream Mesa/freedreno bug on a8xx WSI.**~~ ⚠️ **This attribution was wrong — see §4.5.** The
cause is in our own build configuration, and it is fixed. The measurements above are still
accurate; only the diagnosis was.

The reasoning that misled: swapping *only* the Vulkan driver changed the result, so the driver
looked guilty. But swapping the driver also swaps which WSI decides the swapchain image layout,
and that is where the actual bug was.

⚠️ **This supersedes the optimistic reading of `devices.md`.** The GL probe passes on Turnip because
it renders **offscreen** (4×4 OSMesa buffer, `glReadPixels`) and never presents a frame. Probe-green
says nothing about presentation.

### 4.3 Voxy's RocksDB storage has no Android natives

`org.rocksdb.NativeLibraryLoader` → `RuntimeException: null was not found inside JAR`, then
`Shutting down voxy instance`, and the world load aborts.

Voxy registers pluggable backends (`RocksDB`, `LMDB`, `Memory`, `Redis`, …). LMDB and the ZSTD
compressor also go through LWJGL natives shipped for **linux/windows only**, so they will fail the
same way. Fixed by setting the per-world config to the pure-Java `Memory` backend:

```json
{ "version": 1, "disabled": false,
  "sectionStorageConfig": { "TYPE": "Serializer", "storage": { "TYPE": "Memory" } } }
```

in `saves/<world>/voxy/config.json`. (Memory does not persist LODs between sessions — fine for
testing, not for real use. A durable Android backend is an open question.)

### 4.4 Voxy requests a 4 GiB geometry buffer

`RenderResourceReuse.getGeometryBufferSize()` computes

```
min( nextPow2(ssboMaxSize) << 1, 4 GiB ) - 1024
```

Zink reported `GL_MAX_SHADER_STORAGE_BLOCK_SIZE = 2147483647`, giving **exactly 4294966272** — the
number in the failure. `GL_OUT_OF_MEMORY in glNamedBufferStorage`, then
`Unable to allocate geometry buffer using workaround, got gl error 1285`.

There is **no Voxy config knob** for this; it is driven purely by what the driver advertises. Fixed
by adding an env-tunable cap to Zink (`zink_screen.c`, patch in the fork tree):

```
ZINK_MAX_SSBO_SIZE_MB=128   →  "ZINK: capping max SSBO size to 128 MB (was 2147483647)"
                            →  "Allocated new geometry buffer: 536870912"
```

This is the plan's §1.2 prediction landing exactly as written: Voxy sizes for desktop and needs a
conservative mobile config.

### 4.5 The real cause of the Turnip tiling: Mesa's fallback gralloc, blinded by our build flags

**This is the fix that unblocked everything.** The tiling in §4.2 is not an a8xx WSI bug. Turnip
was being told nothing about the layout of the buffers it renders into, so it chose its own.

Both Mesa builds use `-Dandroid-stub=true -Dplatform-sdk-version=30`. In `meson.build` (the
`with_platform_android` block) that compiles out **both** gralloc metadata backends:
`dep_android_ui` (IMapper5) needs sdk ≥ 35 *and* non-stub; `dep_android_mapper4` needs non-stub.
The device runs QtiMapper5, so the right backend exists in-tree and was simply never built. Mesa
therefore lands in `u_gralloc_fallback.c`, which for freedreno sniffs a `'gmsm'` magic word out of
the vendor-private native handle and picks `QCOM_COMPRESSED` or `LINEAR` from one flag bit.

Instrumenting that function on-device shows the heuristic **does not match at all** here:

```
MESA: Using fallback gralloc implementation
MESA: fallback gralloc: numFds=2 numInts=34 magic=0x00000000 flags=0x00000001
      -> modifier=0xffffffffffffff        # DRM_FORMAT_MOD_INVALID
```

`magic=0x00000000`, so the sniff never fires and the modifier stays `MOD_INVALID` — "layout
unknown" — and Turnip falls back to its own tiled/UBWC layout while the display scans the buffer
out as linear. That is precisely the measured 64×16 signature, and it explains why
`TU_DEBUG=noubwc` fixed the *colours* but not the *tiling*: noubwc removes compression, which was
never the issue; the layout was.

Fixed by forcing the modifier, patch in `patches/mesa-26.1.6-gralloc-force-linear.diff` (applies
to `mesa/`, upstream 26.1.6), gated on `FD_GRALLOC_FORCE_LINEAR=1` and shipping the same
diagnostic log line above. With it, **Turnip presents correctly** — clean panorama and gameplay,
no `TU_DEBUG` flags at all.

This is a workaround, not the proper fix. The proper fix is to build with a real gralloc backend
(`u_gralloc_imapper5`) so Mesa negotiates the actual modifier instead of guessing — see §8.

### 4.6 The proprietary Qualcomm driver cannot compile Voxy's MDIC shaders

The blocker the previous session ended on, now diagnosed and moot. Entering a world killed the JVM
with no Java exception. The `hs_err` pid file names the frame outright:

```
SIGSEGV (0xb) at pc=0x0000006f800c5e24
Problematic frame:
C  [libllvm-qgl.so+0x30ae24]
```

`/vendor/lib64/libllvm-qgl.so` is **Qualcomm's proprietary shader compiler**; the mmap table
confirms `vulkan.adreno.so` loaded and no Turnip. Last Java activity is
`MDICSectionRenderer.<init>` → `Shader$Builder.compile`. So it is the vendor Vulkan driver's
SPIR-V compiler that segfaults, not Zink's SPIR-V generation.

There is no config-level dodge: `AbstractSectionRenderer$Factory` suggests pluggable backends, but
`mdic/` is the **only** one shipped in 0.2.18, so Voxy cannot be pointed at another renderer.

**Fixed by not using that driver.** Once §4.5 made Turnip usable, Mesa's own compiler handles the
same shaders and the crash is gone — the MDIC program compiles and the render system comes up.
This is why §4.5 was the critical path and not merely a quality issue: the two blockers were
mutually exclusive escapes, and only the Turnip road leads anywhere.

### 4.7 §4.3 was only ever fixed for one world — every new world and server re-breaks

**§4.3's fix was per-world and was mistaken for a global one.** The `Memory` backend was set by
writing `saves/New World/voxy/config.json` by hand, which fixes exactly that one world. Symptom
elsewhere: a **stuck loading bar** when creating a new singleplayer world, and a stuck
**"saving world"** when joining a server. It is the §4.3 failure verbatim —
`RocksDBStorageBackend` → `NativeLibraryLoader` → `RuntimeException: null was not found inside
JAR` → `Shutting down voxy instance` — just in a world nobody had seeded.

There are **two** config locations, and both are per-world:

| | path |
|---|---|
| singleplayer | `saves/<world>/voxy/config.json` |
| multiplayer | `.voxy/saves/<server-host>/config.json` |

`StorageConfigUtil.getCreateStorageConfig(...)` writes `config.json` the first time Voxy sees a
world, and the default it writes is **hardcoded** to `CompressionAdaptor(ZSTD) → RocksDB`. There is
no global setting to change it, so every new world and every new server gets a broken config.

Of Voxy's backends only `Memory` works on Android at all — LMDB and the ZSTD compressor use LWJGL
natives shipped for linux/windows only, RocksDB has no Android build, and Redis needs a server.
`Memory` does not persist LODs between sessions, so this is still not a real answer, just a working
one.

✅ **Superseded by `voxy-android-compat` (§10).** `VoxyClientInstanceMixin` replaces the *default*
storage config, so new worlds and servers get `Memory` without intervention. Verified by deleting a
world's `config.json` and rejoining: Voxy wrote `"TYPE": "Memory"` itself.

`scripts/fix_voxy_storage.sh` is still worth keeping for **repairing worlds that already have a
config on disk** — the mixin only changes what gets written for a world with no config yet,
deliberately, so that a config a user chose is never overwritten.

⚠️ **The script's target changed with §11.** It used to repoint configs at `Memory`; it now targets
`RocksDB`, because Memory is the backend that crashes (§4.8). Running the old version against a
working world would have broken it. Worlds seeded during the Memory era do **not** self-heal — they
have a config already, so the mixin leaves them alone. Audit with `--list` and repair with a bare
run; two worlds including a multiplayer server were found still on Memory after §11 landed.

### 4.8 The `Memory` backend crashes the process by exhausting `vm.max_map_count`

✅ **Fixed by §11** — Voxy now uses RocksDB with real Android natives, so sections go to disk and
the live buffer count stays bounded. Verified: 8+ minutes where this used to die in 1–2. The
analysis below stands and is the basis of the two upstream Voxy reports in §8.3.

Flying around for a few minutes kills the game. It presents two ways depending on who asks for
memory first, which is why it looked like two bugs:

| | symptom |
|---|---|
| Voxy asks | freeze, then `SIGSEGV` in `StubRoutines::copy_byte_f` at `si_addr: 0x0` |
| the JVM asks | clean abort, "Native memory allocation (malloc) failed", no freeze |

**It is not a RAM shortage.** At the moment of death: `MemFree 2.1 GB`, `SwapFree 5.8 GB`, and

```
Total number of mappings: 66139
/proc/sys/vm/max_map_count: 65530
```

The process ran out of *memory mappings*, so every further `mmap`/`mprotect` failed with `ENOMEM`
regardless of free RAM. ⚠️ An earlier reading of this — that a 9209 MB heap was starving native
memory — was wrong, and lowering `ramAllocation` accordingly did nothing. Heap size is orthogonal.

The mapping census from the `hs_err`:

```
29977  [anon:scudo:secondary]     <- 29395 of them exactly 68 KB
29092  unnamed 8 KB               <- the paired guard regions
 ~7000 everything else            <- JVM, libraries, stacks
```

`MemoryStorageBackend` keeps `Long2ObjectMap<MemoryBuffer>[]` and stores a `.copy()` of every
section forever. Each `MemoryBuffer` is one `MemoryUtil.nmemAlloc`, and the section size is
**65,840 bytes — 304 bytes over 65,536**, just past the largest size class Android's scudo serves
from its primary allocator. Everything larger goes to the secondary allocator, which `mmap`s each
allocation individually. So every section costs ~2 VMAs, ~29k sections ≈ 59k mappings, plus ~7k
baseline: exactly the cap. A few hundred bytes of buffer size is the difference between sharing a
region and owning a mapping.

Two distinct Voxy bugs sit underneath, both worth reporting:

1. `MemoryBuffer` never checks `nmemAlloc` for NULL. `nmemAlloc` is raw `malloc` and returns NULL
   on failure rather than throwing (unlike `memAlloc`), so the null propagates into a `memcpy` and
   becomes an unattributable SIGSEGV instead of an `OutOfMemoryError` naming Voxy.
2. One mapping per LOD section, at a size sitting just over the allocator's threshold.

Reproduced three times, and the mapping total is the same number every time — this is a hard
ceiling being hit deterministically, not a random memory event:

| run | heap | elapsed | mappings | who died |
|---|---|---|---|---|
| patched jar | 9209 MB | 4m30s | (report truncated) | Voxy `MemoryBuffer` → SIGSEGV |
| patched jar | 4178 MB | 1m00s | 66139 | C2 compiler thread |
| compat mod, unpatched Voxy | 4178 MB | 1m53s | 66139 | C2 compiler thread |

The third run matters: `voxy-android-compat` (§10) changes nothing here, as expected. It fixes
*starting*; this is about *staying up*, and only a backend that stops holding everything resident
will fix it. Note also that heap size moves the time-to-death around only because it changes how
fast sections are ingested — the ceiling itself is unmoved.

No mitigation is available on this device: raising `max_map_count` needs root (`su` absent,
`adbd cannot run as root`), and because the backend never evicts, lowering
`section_render_distance` only delays it. **The fix is to stop using `Memory` — see §11**, which
gives Voxy's own RocksDB backend the Android natives it was missing. Note the ~29k-live-buffer
ceiling applies whatever the backend, so any future cache layer has to be bounded.

### 4.9 Zink crashes in renderpass tracking under a shaderpack (`ZINK_DEBUG=norp`)

With Iris + a Voxy-aware shaderpack (Complementary Reimagined r5.8.1), the game died a few frames
after world load, deterministically — two runs a minute apart crashed at the identical address:

```
SIGSEGV, si_addr: 0x004f000000140014
C  [libgallium_dri.so+0xc57a64]  threaded_context_get_renderpass_info+0x18
C  [libgallium_dri.so+0xc9c598]  zink_batch_rp+0x17c
C  [libgallium_dri.so+0xd10718]  zink_draw<...>
C  [libgallium_dri.so+0xc57bc4]  tc_batch_execute
C  [libgallium_dri.so+0xab8f88]  util_queue_thread_func
```

(Android reports the follow-on abort as signal 6; the underlying fault is the SIGSEGV above.)

This is **in our Zink**, not Voxy or Iris. `zink_screen.c` turns on
`driver_workarounds.track_renderpasses` for `VK_DRIVER_ID_MESA_TURNIP` among others — an
optimisation for tile-based GPUs, where knowing a renderpass's contents up front avoids needless
tile loads and stores. That flag is what sets `parse_renderpass_info` on the threaded context, and
`threaded_context_get_renderpass_info` is exactly where it dies, on a garbage pointer.

Zink already has an env override for it, so no rebuild was needed:

```
ZINK_DEBUG=norp     -> screen->driver_workarounds.track_renderpasses = false
```

Added to the renderer plugin's `pojavEnv` (§2). World load and several minutes of play are stable
with it. **Cost:** losing a tiler optimisation, so some performance is given up — unmeasured. The
underlying bug is in Mesa 25.0.7's threaded-context renderpass parsing and may well be fixed
upstream, but the fork is pinned to 25.0.7 (§5), so `norp` is the practical answer.

---

## 5. The Mesa fork — do not reinvent it

Zalith's Kopper Zink is **not** stock Mesa. It comes from
`gitlab.freedesktop.org/Swung0x48/mesa.git` (submodule `mesa-kopper` of AngelAuraMC's
`amethyst-prebuilt-libraries`), branch `23.0-kopper-android`, pinned at `9ea0decb31` — which
matches the `git-9ea0decb31` in the shipped `GL_VERSION` string. Build recipe:
`aamc-prebuilt/renderers/mesa-libs/libs/kopper_zink/builddirs/build_zink_builddirs.sh`.

I first tried porting patches to upstream Mesa 26 and got three deep before finding a fourth that
was a whole subsystem. **Don't.** Build the fork.

Patches upstream does NOT have (found the hard way):

1. `VULKAN_PTR` in `zink_screen.c` — the launcher loads Turnip via a linker-namespace bypass and
   passes the loader handle in this env var. Without it Zink dlopens the system loader and binds
   the proprietary driver.
2. **Android desktop-GL gate** — upstream `eglcurrent.h` has
   `#if HAVE_OPENGL && !DETECT_OS_ANDROID  /* OpenGL is not a valid/supported API on Android */`.
   Without lifting it you get an ES 3.1 context and Minecraft dies on desktop-only enums
   (`GL_INVALID_ENUM in glEnable(GL_TEXTURE_CUBE_MAP_SEAMLESS)`).
3. `droid_swap_buffers_kopper` + Android `kopper_CreateSurface` — a dedicated Kopper present path.
   Upstream has only the generic `droid_swap_buffers`. Missing this = **renders fine, presents
   nothing** (black screen, game fully interactive).

### The branch actually used

`25.0-kopper-android` (Mesa **25.0.7**, ~11 patches). It has #2 and #3 already; I added #1 and the
SSBO cap (§4.4). Newest branch available; there is no 26.x branch.

⚠️ **Mesa 25.0.7 has no Adreno 830 support**, so a matched Turnip cannot be built from this tree —
which is why the working config uses the proprietary Vulkan driver.

### Build

```sh
cd aamc-prebuilt/swung-mesa
export PATH=/home/alex/Documents/Code/zalith-voxy/tools/bin:$PATH:$HOME/.local/bin
meson setup build-android --cross-file cross-android-aarch64.ini \
  -Dplatforms=android -Dplatform-sdk-version=30 -Dandroid-stub=true \
  -Dxlib-lease=disabled -Degl=enabled -Dgbm=disabled -Dglx=disabled \
  -Dllvm=disabled -Dopengl=true -Dvulkan-drivers= -Dgallium-drivers=zink \
  -Dzstd=disabled -Dglvnd=false -Degl-lib-suffix=_mesa \
  -Dbuildtype=release -Dstrip=true -Db_lto=false -Dcpp_link_args="-static-libstdc++"
ninja -C build-android src/egl/libEGL_mesa.so src/gallium/targets/dri/libgallium_dri.so
```

Then copy both into `kopper-zink26-plugin/app/src/main/jniLibs/arm64-v8a/`, run
`patchelf --set-rpath '$ORIGIN'` on each, rebuild the APK, reinstall.

Packaging gotchas, all load-bearing:

- `-Degl-lib-suffix=_mesa` produces `libEGL_mesa.so` (don't rename by hand — the soname matters;
  `libEGL.so` collides with Android's system EGL).
- `RUNPATH=$ORIGIN` is required so `libEGL_mesa.so` finds `libgallium_dri.so` in the plugin dir.
- The plugin must be a **v1** renderer plugin: only a *selected* v1 plugin's `nativeLibraryDir` is
  added to `LD_LIBRARY_PATH` (`Launcher.getLibraryPath()`). v2 plugins cannot host libraries.
- v1 plugins **bypass** the launcher's Mesa env block, so the plugin must declare `LIBGL_ES=3`,
  `MESA_LOADER_DRIVER_OVERRIDE=zink`, `LIB_MESA_NAME` itself. Without `LIBGL_ES=3` the launcher
  derives the nonsense value `3_desktopgl_zink_kopper` from the renderer id.
- The EGL name needs a **leading `/`** in the `renderer` meta-data (`:...:/libEGL_mesa.so`) —
  `progressEglName()` expands that against the plugin dir. A bare name resolves to the launcher's
  own copy instead.
- Ship a `libhardware.so` stub returning **-1**. Mesa 26+ links libhardware, which is not in
  Android's `public.libraries.txt`; Mesa's own stub returns *success* with the module pointer
  unset, which would send `u_gralloc_qcom_create` off a bogus pointer. -1 falls through to
  `u_gralloc_fallback` cleanly. Also ship `libcutils.so` (also non-public; copied from the AAR).

---

## 6. Changes inside the launcher (now `patches/zalith-launcher-glprobe.diff`)

Uncommitted, on top of `78bdf92`:

| File | Why |
|---|---|
| `src/main/jni/glprobe/` | native desktop-GL capability probe (`gl_probe.c`, `jsonw.[ch]`) |
| `src/main/jni/Android.mk` | adds the `gl_probe` module |
| `utils/device/GLProbe.kt` | JNI binding + `GLProbeReport` model |
| `src/test/.../GLProbeReportTest.kt` | 7 schema tests, all passing |
| `src/androidTest/.../GLProbeDeviceTest.kt` | on-device probe + driver-plugin discovery test |
| `build.gradle.kts` | `testInstrumentationRunner` (was missing entirely); `debug_keystore_path` property |
| `jniLibs/arm64-v8a/libvulkan_freedreno_v26.so` | 16 MB A/B test artifact — **redundant now**, the driver plugin supersedes it; safe to delete |
| `docs/` | RECON, DEVICES, TURNIP_BUILD, GLPROBE_SCHEMA, this file |

`build.gradle.kts` note: the debug keystore password is a repo secret. `-Pdebug_keystore_path=`
lets you point at a locally generated keystore; generate one with `keytool` (see
[building.md](building.md)). No keystore is committed here.

Two upstream launcher bugs found while working here, both documented in `launcher-internals.md`:

- `vulkan_check` is compiled **without** `ADRENO_POSSIBLE` (the guard sits after
  `BUILD_SHARED_LIBRARY` and is then wiped by `CLEAR_VARS`), so the Vulkan checker silently probes
  the *system* driver, never Turnip.
- `load_vulkan()` accepts a Turnip that loads but enumerates **zero devices** — which is exactly
  what the bundled Turnip does on Adreno 830 — and then Zink segfaults. Should enumerate a physical
  device before committing.

---

## 7. Automation — `testloop.sh`

One command per experiment. Configures by rewriting `version.config` (no UI), launches, waits for
the GL context, screenshots, pulls all three logs and prints a verdict.

```sh
scripts/testloop.sh test mesa26 my-label     # set renderer+driver, then run
scripts/testloop.sh run my-label             # run with current config
scripts/testloop.sh logs my-label            # re-pull logs
```

Renderer shorthands: `builtin`, `mesa26` (the fork plugin), `envtune`, `mobilegl`.
Output in `scratchpad/loop/<label>.{png,game.log,stdout.log,logcat.txt}`.

Two traps it already handles, both of which produced **misleading results** before being fixed:
the device dozing (taps ignored, screenshot pure black) and stale logs being reported as if they
belonged to the current run.

Not automated: entering a world. Currently taps `Singleplayer (960,498)` → world row `(800,270)`
→ `Play Selected World (643,911)` at 1920×1080. Fragile; worth folding into the script.

**Beware the device's OLED anti-burn-in screensaver** — it produces a noise pattern that looks
uncannily like a graphics corruption bug. Check `dumpsys activity` before believing a screenshot.

---

## 8. Next steps

Moved to [open-points.md](open-points.md), so there is one list rather than two that drift apart.

### Building the plugin APKs without a JDK

This machine has JREs only — no `javac` — so Gradle cannot build the plugins. Both plugin APKs are
`hasCode="false"` with no real resources, so they can be assembled with SDK build-tools alone:
`aapt2 link` a manifest (add a `package=` attribute, which Gradle would otherwise inject from
`namespace`), copy in `lib/`, then `zip`/`zipalign -p 4`/`apksigner`. Two traps: `resources.arsc`
must be **stored uncompressed** (`zip -0`) or install fails with `-124`, and the `versionCode` must
not go backwards. Sign with `~/.android/debug.keystore` (`android`/`androiddebugkey`) so the
signature matches what is already installed and `adb install -r` works.

## 9. Status

Working end to end: LODs render, persist across sessions, survive long play, and work under
Voxy-aware shaderpacks. Current status and what is unverified: [top-level README](../README.md) and
[open-points.md](open-points.md).

---

## 10. `voxy-android-compat` — the mod that replaces the hacks

Lives at `../../../voxy-android-compat/` (see its own `README.md`). A Fabric mod that fixes on the
Voxy side what was previously patched into jars and config files from outside.

| Mixin | Retires |
|---|---|
| `ThreadUtilsMixin` | the bytecode-patched Voxy jar (§4.1) — the **unpatched** release now runs |
| `VoxyClientInstanceMixin` | re-running `fix_voxy_storage.sh` for every new world (§4.7) |

**Stage 1 is complete and verified on device** against unpatched Voxy 0.2.18: the game reaches the
main menu (where the unpatched jar previously died), the log shows Voxy's *own* `ThreadUtils`
handler logging and continuing, and a deleted `voxy/config.json` is recreated by Voxy itself as
`"TYPE": "Memory"`, after which the world loads with the render system up.

Two decisions worth not re-litigating:

- **No fabric-loom.** Every target is a Voxy or LWJGL class, whose names are stable, so nothing
  needs remapping and no Minecraft mappings are required — which sidesteps loom not tracking
  Minecraft 26.1.2. If a mixin ever needs a Minecraft class, this must move to loom.
- **Compiler must be JDK 25.** Voxy ships class file version 69, which a JDK 21 compiler will not
  read off the classpath. Output is release 21 so the mixin config can stay `JAVA_21`.

Toolchain note: this machine has no system JDK and `sudo` needs a password, so Temurin 21 and 25
were installed **user-locally**, no root, and are selected per build with `JAVA_HOME` so that no
committed file hardcodes a path. This also unblocks building the launcher and the plugin APKs
instead of the `aapt2`-by-hand route in §8.

**Stage 2 — the persistent storage backend — is not started**, and it is what stands between this
and a Voxy that stays up. See §8.6 and §4.8.

---

## 11. RocksDB on Android — ✅ **works; §4.8 is closed**

Lives at `../../../rocksdb-native-plugin/` (see its own `README.md`). This is the answer to §4.8:
stop using `Memory`, and give Voxy's own RocksDB backend the natives it was missing.

**Verified on device 2026-08-09**, with compat mod 0.2.0 and unpatched Voxy 0.2.18:

| check | result |
|---|---|
| RocksDB's loader found the library | no `not found inside JAR` — `System.loadLibrary` path taken |
| `$ORIGIN` resolved the siblings | no `dlopen` / `UnsatisfiedLinkError` naming any shipped lib |
| config Voxy wrote for a fresh world | `"TYPE": "RocksDB"` |
| data actually persisted | `saves/<world>/voxy/` grew to **5.3 GB** on disk |
| survival | **8+ minutes and still running**, vs 1m00 / 1m53 / 4m30 crashes before |
| new `hs_err` | none; newest is still the pre-RocksDB one |

The only error left in the log is the expected `libc.so.6` `UnsatisfiedLinkError`, which the
`ThreadUtilsMixin` path converts and Voxy's own handler logs and survives (§4.1).

⚠️ **New observation — storage growth is fast.** The `voxyworldgenv2` mod is installed and its
`Voxy-WorldGen-Worker` threads pre-generate LOD terrain continuously, so `voxy/` grew at roughly
**500 MB/min while the player stood still**, reaching 5.3 GB in ~9 minutes. That is the same data
volume that used to accumulate in RAM — ~29k sections × 64 KiB ≈ 1.9 GB is exactly what killed the
Memory backend in the first minute — only now it lands on disk, which is why the crash is gone.
The device has 235 GB free so this was not a problem here, but growth is unbounded until the
generation pass finishes, and it is worth watching on smaller devices. Not yet established:
whether compression is actually on (Voxy's backend references both `NO_COMPRESSION` and
`ZSTD_COMPRESSION`; which it selects here was not checked), and whether RocksDB compacts this down.

### Why this beats writing our own backend

A prebuilt Android build already exists — `io.maryk.rocksdb:rocksdb-android` (marykdb), which
publishes AARs containing `librocksdbjni.so` and friends for arm64-v8a, up to 10.10.1. So there is
no cross-compiling of RocksDB, and no storage code of our own to own and debug. It also brings
compression: RocksDB compresses internally with its own bundled zstd, which is exactly what Voxy's
`CompressionAdaptor(ZSTD)` cannot do here (LWJGL ships zstd natives for linux/windows only).

### Why nothing needs patching

`org.rocksdb.NativeLibraryLoader.loadLibrary()` tries `System.loadLibrary("rocksdbjni")` —
resolved against `java.library.path` — **before** its extract-from-jar fallback. That fallback is
what fails on Android with `null was not found inside JAR`. `NativePluginManager.getPaths()` puts a
native plugin's `nativeLibraryDir` on the JVM library path (`Launcher.getRuntimeLibraryPath()`), so
simply shipping the `.so` in such an APK is enough. Voxy and `rocksdbjni` are untouched.

The launcher's native-plugin contract, for reference: application meta-data `FCLNativePlugin=true`,
`des=<display name>`, and `environment` — which is **required even when empty**, because
`parseApkPlugin()` returns early if it is absent and the plugin is then silently ignored. Entries
in `environment` are appended verbatim to the JVM command line (that is how `zstd_dhcompat` passes
`-DZstdNativePath=...`); RocksDB needs none.

### The two things most likely to break

1. **`$ORIGIN`.** `librocksdbjni.so` has no RUNPATH and `NEEDED` entries for `librocksdb.so`,
   `libsnappy.so`, `libbz2.so`, `liblz4.so`, `libzstd.so`, `libc++_shared.so`. Native-plugin dirs
   go on the JVM's library path but **not** into the `LD_LIBRARY_PATH` env var
   (`getRuntimeLibraryPath()` has them, `getLibraryPath()` does not), so the linker finds the JNI
   library and then cannot resolve its siblings. Every shipped `.so` was given `RUNPATH=$ORIGIN`
   with `patchelf`, and this survives APK packaging (checked). **Re-apply it if the libraries are
   ever re-imported** — same rule as §5.
2. **Version skew.** Voxy bundles `rocksdbjni` 10.2.1; the natives are 10.4.2, the nearest
   published build. Checked by diffing declared natives against exported symbols: 1522 declared,
   12 absent, and none of the 12 are among the 37 entry points Voxy actually calls
   (`open`/`get`/`put`/`delete`/`newIterator`/`flushWal` plus options). Residual risk is a changed
   *signature* on a non-overloaded method, invisible to a symbol-name check; it would fail loudly
   on first call rather than corrupt anything.

### Testing it

`scripts/deploy_rocksdb_test.sh` installs the plugin, pushes the matching compat mod
(**0.2.0** — its default config is `RocksDB`, not `Memory`), and clears one world's storage config
so the new default is exercised. Then `scripts/testloop.sh run rocksdb`, enter the world, and
`scripts/deploy_rocksdb_test.sh --check`.

One check in that script does **not** work: the live mapping count. `/proc/<pid>/maps` of another
app's process is unreadable without root, so the mapping ceiling cannot be observed directly on a
production build. Survival past the old 1–2 minute crash is the usable proxy, and the persisted
data on disk is what proves the native library actually ran — RocksDB cannot write SST files
without it.

**If it ever regresses**, the fallback is unchanged: compat mod 0.1.0 defaults to `Memory`, which
starts reliably and dies after a couple of minutes. Keep that jar.

---

## 12. Iris and shaders (M3) — works, but the shaderpack must support Voxy

Verified 2026-08-09. Two separate things were in the way, and only the first is a bug.

### 12.1 The mod set has a version triangle

Enabling Iris crashed the game during Fabric **mod resolution**, before Minecraft started — hence no
crash report, just a 2 KB log:

```
Mod 'Iris' 1.10.9+mc26.1.1 requires any 0.8.x version of 'Sodium',
  but only the wrong version is present: 0.9.1+mc26.1.2!
Mod 'Sodium' 0.9.1+mc26.1.2 is incompatible with version 1.11.1 or earlier of 'Iris'
```

Fabric's suggested fix — downgrade Sodium — is **wrong here**, because Voxy pins Sodium exactly:
`"sodium": ["=0.0.0", ">=0.9.1- <=0.9.1"]`. The resolution is to go forward instead:
**Iris 1.11.3+mc26.1.2**, which declares `sodium: 0.9.x` and does not list Voxy in `breaks`.
Working set: `iris 1.11.3` · `lithium 0.24.2` · `sodium 0.9.1` · `voxy 0.2.18` ·
`voxy-android-compat 0.2.0`. Lithium was never implicated.

### 12.2 Voxy LODs only render under shaders if the *shaderpack* supports Voxy

With Complementary Reimagined active, LODs vanished: fog began exactly at the vanilla render
distance. This is **not** a bug in this stack.

Voxy ships real Iris integration (`client/iris/`, mixins into `IrisRenderingPipeline`,
`ProgramSet`, `MatrixUniforms`), and `IrisUtil.SHADER_SUPPORT` is a compile-time constant set to
**true** in 0.2.18, so the feature is enabled. But `MixinShaderPackSourceNames` registers three
extra source names the pack must provide:

```
voxy.json    voxy_opaque.glsl    voxy_translucent.glsl
```

⚠️ **Version matters, and an earlier draft of this section got it wrong.** Complementary Reimagined
**r5.7.1** ships **0** of them (it has 14 `dh_*` files — Distant Horizons support, not Voxy), which
is why LODs vanished under it. **r5.8.1 ships 12 voxy files and works.** Voxy shaderpack support is
recent, so an old copy of a pack that supports it today will still fail — check the pack itself
before concluding anything:

```sh
unzip -l <pack>.zip | grep -i voxy
```

**The one-line diagnostic** is in the game log:

| pipeline reported at world load | meaning |
|---|---|
| `NormalRenderPipeline` | no shaders, **or** a shaderpack without Voxy support — LODs will not draw under shaders |
| `IrisVoxyRenderPipeline` | the pack supplies Voxy programs — LODs draw |

Confirmed with `Just Colored Lighting 0.9.9` (supports 26.1.2 and ships `voxy.json`,
`voxy_opaque.glsl`, `voxy_translucent.glsl` plus per-dimension variants): the log switched to
`IrisVoxyRenderPipeline`, and at vanilla `renderDistance:2` terrain rendered to the horizon with
shaders on — the same honest test used for M2. Screenshot
`docs/images/voxy-lod-with-shaders.png`.

So M3 is **met for packs that support Voxy**. Making an arbitrary pack work means authoring those
three files for it, which is shaderpack work rather than anything to do with Android or the Mesa
stack.
