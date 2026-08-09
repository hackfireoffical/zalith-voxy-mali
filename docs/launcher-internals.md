# Phase 0 — Desktop-GL / Voxy Recon

**Repo snapshot:** `ZalithLauncher/ZalithLauncher2` @ `78bdf92` (shallow clone, depth 50)
**Date:** 2026-08-08
**Scope:** answer the five Phase 0 questions from the Voxy-on-Zalith plan. No code changes.

All ten plan §1.3 anchor paths were verified to exist at this commit. Line numbers below are
from this commit and will drift.

---

## TL;DR — five findings that change the plan

1. **`MESA_GL_VERSION_OVERRIDE=4.6` / `MESA_GLSL_VERSION_OVERRIDE=460` are already set
   unconditionally** for every non-GL4ES built-in renderer. The plan's "do not set this by
   default" instruction describes a state the launcher is not in, and the Phase 2 acceptance
   criterion "F3 shows GL 4.6" is **invalid as written** — that string is forced regardless of
   what the driver actually backs.
2. **KopperZink is real and functional** — see the correction below. Its libraries ship in a
   local AAR, `ZalithLauncher/libs/kopper-zink-release.aar`, pulled in by a `fileTree` glob.
3. **A second, independent Zink path also exists:** the native `vulkan_zink` renderer path
   (Zink + Turnip over the OSMesa bridge) driving the bundled `libOSMesa_8.so`
   (**Mesa 23.0.4**). It has no Kotlin `RendererInterface` exposing it — the native handler is
   dead code reachable only by setting `POJAV_RENDERER=vulkan_zink` by hand. Phase 2 can build
   on either; KopperZink is the one users already have.
4. **Bundled Mesa is 23.0.4**, below the plan's ~24.x threshold. The "update the bundled Mesa"
   subtask is real, but is *not* a blocker: every Voxy hard-gate extension and entry point is
   already compiled into the 23.0.4 binary.
5. **The Vulkan checker is in-process JNI**, not a separate process. The plan's preference for
   a crash-isolated probe is a deliberate *departure* from the house pattern, not a copy of it.

---

## Q1 — Where does `libEGL_mesa.so` come from, and what Mesa version?

> ### ⚠️ Correction (verified on-device, 2026-08-09)
>
> **The original conclusion in this section was wrong.** `libglxshim.so` and `libEGL_mesa.so`
> ship in a local AAR: **`ZalithLauncher/libs/kopper-zink-release.aar`**, package
> `org.angelauramc.mesa_zink_kopper`, pulled in by
> `implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))`
> at `ZalithLauncher/build.gradle.kts:257`. The AAR carries, per ABI:
> `libEGL_mesa.so`, `libglapi.so`, `libglxshim.so`, `libcutils.so` and
> `libzink_dri.so` (12.5 MB, **Mesa 23.0.4**).
>
> Confirmed by listing the installed APK's native lib directory on an Odin 3 — both a build
> from this tree and the official 2.4.10 release contain all of them.
>
> The original search covered `jniLibs/`, `Android.mk`, Gradle download steps and CI, but not
> local `.aar` files, and the string-literal grep only matched `*.kt/*.c/*.h/*.mk/*.java`. The
> lesson for future recon: **`fileTree` dependency globs hide artifacts from source grepping.**
>
> Consequences: the built-in Kopper Zink renderer **is** functional and is a legitimate Phase 2
> base; open question 1 below ("is KopperZink dead code?") is answered — it is not. The Mesa
> version is 23.0.4 either way, so the "bundled Mesa is old" finding stands unchanged.

### Original (incorrect) analysis, kept for the record

`libEGL_mesa.so` and `libglxshim.so` are referenced only here:

- `ZalithLauncher/src/main/java/com/movtery/zalithlauncher/game/renderer/renderers/KopperZinkRenderer.kt:38` → `getRendererLibrary() = "libglxshim.so"`
- `KopperZinkRenderer.kt:40` → `getRendererEGL() = "libEGL_mesa.so"`

A repo-wide search for these names across `*.kt`, `*.c`, `*.h`, `*.mk`, `*.java` returns those
two lines and nothing else. Neither library is:

- present in `ZalithLauncher/src/main/jniLibs/` for **any** ABI (arm64-v8a, armeabi-v7a, x86, x86_64),
- built by `ZalithLauncher/src/main/jni/Android.mk` (built modules are: `pojavexec`,
  `vulkan_check`, `exithook`, `driver_helper`, `linkerhook`, `pojavexec_awt`, `awt_headless`,
  `awt_xawt`),
- downloaded by Gradle or by any `.github/workflows/*.yml` step.

`PathManager.DIR_NATIVE_LIB` is `context.applicationInfo.nativeLibraryDir`
(`path/PathManager.kt:70`) — i.e. the APK's own extracted native libs. Since these two `.so`
files never enter that directory from this source tree, **the built-in "Kopper Zink" renderer
is non-functional in a build made from this repo alone.** It is either vestigial or depends on
libraries injected at release time / supplied by an external renderer-plugin APK.

> ~~**Action:** do not build Phase 2 on KopperZink...~~ **Superseded by the correction above.**
> KopperZink is backed by a local AAR and works; it is a valid Phase 2 base.

### What *is* bundled, and its Mesa version

Extracted via `strings <lib> | grep -oE "Mesa [0-9]+\.[0-9]+\.[0-9]+"`:

| Library (arm64-v8a) | Mesa version | Used by |
|---|---|---|
| `libOSMesa_8.so` | **23.0.4** | `FreedrenoRenderer` (`gallium_freedreno`) |
| `libOSMesa_2300d.so` | 23.0.0-devel | `PanfrostRenderer` (`gallium_panfrost`) |
| `libOSMesa_2121.so` | 21.2.1 | `VirGLRenderer` (`gallium_virgl`) |
| `libvulkan_freedreno.so` | (Turnip ICD, 9.9 MB) | all Zink paths |

All are below the plan's ~24.x threshold; **23.0.4 is the newest available in-tree**.

### Does 23.0.4 carry what Voxy needs?

Symbol/string presence in `libOSMesa_8.so` — all **PRESENT**:

`GL_ARB_indirect_parameters`, `GL_ARB_shader_draw_parameters`, `GL_ARB_buffer_storage`,
`GL_ARB_direct_state_access`, `GL_ARB_compute_shader`, `GL_ARB_sparse_buffer`,
`GL_ARB_gpu_shader_int64`, `glMultiDrawElementsIndirectCount`, `glDispatchComputeIndirect`,
`glNamedBufferStorage`, and the `zink` driver itself.

**Caveat, and it is the whole point of Phase 1:** these strings prove the driver was *compiled*
with support. They say nothing about whether Zink *advertises* the extension at runtime on a
given device, which depends on the Vulkan features Turnip exposes for that Adreno generation.
Only an on-device probe settles it. This finding lowers the risk that the bundled Mesa is a
hard blocker; it does not remove the need for the probe.

---

## Q2 — How does `getRendererEnv()` reach the game process?

Chain, all in `game/launch/GameLauncher.kt`:

1. `getLaunchEnv()` builds `envMap`; at line **171** it sets `DRIVER_PATH` from
   `DriverPluginManager.getDriver().path`, then at **176-178** calls `setRendererEnv(envMap)`
   when a renderer is valid.
2. `setRendererEnv()` (line **369**) does, in order:
   - `opengles2*` ids get the GL4ES `LIBGL_*` block (**373-379**);
   - **line 381:** `envMap += renderer.getRendererEnv().value` — the renderer's own map merges in here;
   - **line 383-385:** `getRendererEGL()` → `POJAVEXEC_EGL`;
   - **line 387:** `POJAV_RENDERER = rendererId`;
   - **line 389:** `if (RendererPluginManager.selectedRendererPlugin != null) return` — v1 plugins
     skip everything below (note: this checks the **v1** manager only, not `RendererV2PluginManager`);
   - **lines 391-400**, for any renderer that is not `GL4ESRenderer`/`NGGL4ESRenderer`:
     ```
     MESA_LOADER_DRIVER_OVERRIDE = zink
     MESA_GLSL_CACHE_DIR         = PathManager.DIR_CACHE
     MESA_GL_VERSION_OVERRIDE    = 4.6
     MESA_GLSL_VERSION_OVERRIDE  = 460
     force_glsl_extensions_warn  = true
     allow_higher_compat_version = true
     allow_glsl_extension_directive_midshader = true
     LIB_MESA_NAME               = loadGraphicsLibrary()
     ```
   - **402-417:** `LIBGL_ES` fallback if not already set.
3. Native side re-applies its own `setenv()` in `jni/egl_bridge.c:pojavInitOpenGL()` (line
   **121**), keyed on `POJAV_RENDERER`, with overwrite=1 — so **native wins over Kotlin** for
   `GALLIUM_DRIVER`, and for `MESA_LOADER_DRIVER_OVERRIDE` in the `gallium_freedreno` case
   (forced to `kgsl`, lines 150-157).

### Consequences for the plan

- **The version override is already global.** Plan §4.1's "do not set `MESA_GL_VERSION_OVERRIDE`
  by default; add a diagnostic toggle" is really *"remove an existing unconditional override and
  put it behind a toggle"* — a behaviour change affecting Freedreno/Panfrost/VirGL/KopperZink
  users, not a new opt-in. Treat it as its own reviewed change, and expect upstream pushback.
- **Plan §4 acceptance criterion must be rewritten.** "In-game F3 reports GL 4.6" is worthless
  while `MESA_GL_VERSION_OVERRIDE=4.6` is set: Mesa will report 4.6 even when features are
  missing. The real gate is the Phase 1 probe's *proc-resolution and extension* rows.
  Fortunately Voxy's own gate (`glMultiDrawElementsIndirectCountARB` resolving, per plan §1.2)
  is proc-based and so is not fooled by the override either — a forced-4.6 device with an
  unbacked driver will fail Voxy's check honestly rather than crash mysteriously.
- **Shader cache is already configured**, as `MESA_GLSL_CACHE_DIR` (line 393). That is the
  pre-24.x spelling; Mesa 24+ prefers `MESA_SHADER_CACHE_DIR` but still honours the old name.
  When the bundled Mesa is upgraded, set both.

### Per-version env overrides: none exist

There is no user-editable env mechanism for **built-in** renderers — no `customEnv` anywhere.
`envMap[...]` is written only at the `GameLauncher.kt` sites listed above. So plan §4.4's
conditional ("if recon found no per-instance env editor, add one") **fires**: it must be built.

The **renderer_v2 plugin** API does have one (see Q5), which is a strong argument for either
reusing its data model or shipping the profile as a plugin.

---

## Q3 — Turnip ICD: how does Zink find it?

Not via a standard Vulkan loader ICD JSON. Zalith bypasses the Android linker namespace:

1. `GameLauncher.kt:171` exports `DRIVER_PATH = DriverPluginManager.getDriver().path`.
2. `DriverPluginManager.initDriver()` registers the built-in driver with
   `path = context.applicationInfo.nativeLibraryDir` and `name = "Turnip"` — so the default
   `DRIVER_PATH` is the app's own native lib dir, which contains the bundled
   `libvulkan_freedreno.so`. Additional FCL-style plugin APKs (`metaData["fclPlugin"]==true`,
   `metaData["driver"]`) are registered with their own `nativeLibraryDir`.
3. `jni/egl_bridge.c:load_vulkan()` (line **97**) reads `DRIVER_PATH` and `TMPDIR` and calls
   `loadTurnipVulkan(NULL, native_dir, cache_dir)`, unless `POJAV_ZINK_PREFER_SYSTEM_DRIVER` is
   set or API level < 28.
4. `jni/driver_helper/driver_helper.c:loadTurnipVulkan()` (line **61**):
   - bails unless `checkAdrenoGraphics()` (line 16) — spins up a throwaway EGL context and
     string-matches the GLES renderer for Adreno. **This is the hard Adreno gate**, and it is
     native, so any non-Adreno device silently falls back to the system Vulkan driver;
   - `linker_ns_load(native_dir)`, then `linker_ns_dlopen("liblinkerhook.so")` and
     `linker_ns_dlopen(target_driver)` — `target_driver` defaults to `"libvulkan_freedreno.so"`
     when `driver_path` is empty (line 70);
   - hands the driver handle plus `android_dlopen_ext` / `android_get_exported_namespace` to
     `linker_hook_set_handles`, then loads a **private copy** of `libvulkan.so` via
     `linker_ns_dlopen_unique(cache_dir, ...)` so the hooked loader resolves the ICD to Turnip;
   - the resulting loader pointer is exported to Mesa/Zink as `VULKAN_PTR`
     (`set_vulkan_ptr()`, `egl_bridge.c:91`), formatted as a hex `uintptr_t`.

**For the probe:** to test the *same* stack the game will use, the GL probe must replicate this
`DRIVER_PATH`/`TMPDIR` → `loadTurnipVulkan` → `VULKAN_PTR` sequence. It should link against the
existing `driver_helper` module rather than reimplement it — `Android.mk` already exposes
`driver_helper` as a shared library and `vulkan_check` already depends on it, so there is a
working precedent to copy verbatim.

**Bonus finding:** `utils/device/VulkanCapabilities.kt` already requires `multiDrawIndirect`
and `shaderDrawParameters` in `REQUIRED_FEATURES` — precisely the Vulkan-level substrate for
Voxy's `GL_ARB_indirect_parameters` and `gl_DrawID`. A device passing the existing Vulkan
checker is already a decent Voxy candidate, and that check can be cheaply reused as a
pre-filter before the heavier GL probe.

---

## Q4 — How does the Vulkan checker run, and what should the GL probe copy?

**In-process JNI. There is no process isolation today.**

- `utils/device/VulkanCapabilities.kt` → `object VulkanChecker` does
  `System.loadLibrary("vulkan_check")` in its `init`, exposing
  `nativeCheckVulkan(driverPath, nativeDir, cacheDir): VulkanCapabilities?` and
  `nativeSetLogCallback(...)` which pipes native logs into `Logger`.
- Native: `jni/vulkan_checker.c` (385 lines), built as `LOCAL_MODULE := vulkan_check` with
  `LOCAL_SHARED_LIBRARIES := driver_helper`.
- Kotlin guards only `UnsatisfiedLinkError` / `Exception`, and deletes `cacheDir` in `finally`.
  **A native crash takes the launcher process down** — acceptable for Vulkan enumeration, which
  never creates a real rendering context.
- UI: `ui/vulkan_checker/VulkanChecker.kt` + `VCOperation.kt`, driven by
  `viewmodel/VulkanCheckerViewModel.kt` — a `MutableStateFlow<VCOperation>` plus a
  `suspendCancellableCoroutine` (`waitForVulkanChecker()` / `resumeCont()`) so the launch flow
  can block on the user acknowledging the result. This state-machine + continuation pattern is
  exactly what the plan's GL Checker UI should mirror.

**Recommendation (a departure from the house pattern, deliberately):** keep the *UI* pattern but
**not** the in-process execution. The GL probe creates a real GL 4.6 context through Zink on
Turnip and compiles shaders — far more likely to hard-crash or hang than Vulkan property
enumeration. Run it in a separate process with a timeout and exit-code discipline, as plan §3.1
requires. `android:process=":glprobe"` on a headless probe activity is the lowest-friction
option given the probe needs an `ANativeWindow`/EGL display; a forked native binary is cleaner
but has to re-solve asset paths and the linker-namespace setup. **Prefer the `:glprobe`
process.** Note this diverges from `vulkan_check`, and say why in the PR description.

---

## Q5 — Renderer plugin v2 API: in-tree or plugin?

`game/plugin/renderer_v2/` contains `RendererV2Plugin.kt`, `RendererV2PluginManager.kt`, and
`data/{RendererConfig,RendererEnv,EnvSettingUnit,_MMKV}.kt`.

`RendererConfig` (serializable, KDoc in Chinese) carries: `displayName`, `rendererId` (the
launcher writes it to `POJAV_RENDERER` itself — plugins must *not* put it in `env`),
`rendererGLPath`, `rendererEGLPath`, `dlopenLibPaths`, `env`, `minMCVer`, `maxMCVer`.

The `env` list is a sealed interface with three variants — this is the per-renderer settings UI
the built-in renderers lack:

- `NormalEnv(key, value)` — fixed, not user-visible.
- `SelectableEnv(key, title, check, items)` — user picks among preset values; `check` controls
  whether it is toggleable and its default state (`null` = always applied).
- `CustomizableEnv(key, title, defaultValue)` — free-text; skipped when blank/null.

`RendererV2Data` implements `RendererInterface`, using `packageName` as the unique identifier
and `env.getEnv()` (MMKV-backed, so user choices persist) as `getRendererEnv()`.

### Verdict: build the profile **in-tree**, borrow the v2 env model

A v2 plugin must ship its own libraries at concrete paths (`rendererGLPath` /
`rendererEGLPath`), which defeats the main advantage we found in Q1 — that a working Zink stack
(`libOSMesa_8.so` @ Mesa 23.0.4 + `libvulkan_freedreno.so`) is **already bundled in the APK**.
Shipping a plugin would mean duplicating ~30 MB of Mesa.

So: implement `ZinkDesktopGLRenderer` in-tree, but model its user-facing toggles (the
diagnostic version-override switch, `ZINK_DEBUG`) on `SelectableEnv`/`CustomizableEnv` rather
than inventing a new mechanism — and consider promoting that env model out of `renderer_v2` so
built-in renderers can share it. That also satisfies plan §4.4 (the missing per-version env
editor) with one mechanism instead of two.

⚠️ If the env model is generalised, revisit `GameLauncher.kt:389`
(`if (RendererPluginManager.selectedRendererPlugin != null) return`) — it consults only the v1
manager, so the Mesa defaults block behaves inconsistently for v2 plugins already. Worth a
separate upstream bug report regardless of this plan.

---

## Corrections to the plan, consolidated

| Plan section | Says | Reality | Action |
|---|---|---|---|
| §4.1 | "Same `libglxshim.so`/`libEGL_mesa.so` wiring as KopperZink" | Correct — those libs ship in `libs/kopper-zink-release.aar` (Mesa 23.0.4) | Either reuse the KopperZink wiring, or use the `vulkan_zink` + `libOSMesa_8.so` path; both are viable |
| §4.1 | "Do not set `MESA_GL_VERSION_OVERRIDE` by default" | Already set unconditionally at `GameLauncher.kt:394-395` | Reframe as *removing* an existing global override behind a toggle; expect upstream discussion |
| §4.1 | Add shader cache dir env | Already set (`MESA_GLSL_CACHE_DIR`, line 393) | No-op now; add `MESA_SHADER_CACHE_DIR` when Mesa is upgraded |
| §4 acceptance | "F3 reports GL 4.6" | Version string is forced | Replace with probe proc/extension rows |
| §3.1 | "Initialize EGL … same library selection path" | That path is the `driver_helper` linker-namespace bypass | Link `driver_helper`, mirror `vulkan_check`'s module setup |
| §3.1 | Crash-isolate the probe | House pattern (`vulkan_check`) is in-process | Keep the plan's isolation; document the divergence |
| §4.4 | Per-version env editor "if missing" | Missing for built-ins; exists for v2 plugins | Build it, reusing the v2 `Env` sealed model |
| §2 Q1 | Mesa may be < 24.x | It is 23.0.4 | Upgrade is a real subtask, but **not** a Phase 1 blocker — all needed extensions are compiled in |

## Open questions for upstream

1. ~~Is built-in **KopperZink** intentionally backed by an external plugin, or dead code?~~
   **Answered:** backed by the in-repo `libs/kopper-zink-release.aar`; fully functional. No
   longer blocks the Phase 2 design choice.
2. Is the native **`vulkan_zink`** path (`egl_bridge.c:142`, `:207`) deliberately unexposed in
   Kotlin, or was its `RendererInterface` dropped in a refactor? If deliberate, why.
3. Would upstream accept making `MESA_GL_VERSION_OVERRIDE` opt-in, given it changes behaviour
   for four existing renderers?
4. **`vulkan_check` is built without `ADRENO_POSSIBLE`** (found while wiring up the probe in
   Phase 1a). In `jni/Android.mk` the `ifeq ($(TARGET_ARCH_ABI),arm64-v8a) LOCAL_CFLAGS +=
   -DADRENO_POSSIBLE endif` block sits *after* that module's `include
   $(BUILD_SHARED_LIBRARY)`, so it never applies and is then discarded by the following
   `CLEAR_VARS`. Consequence: `vulkan_checker.c` compiles with the `loadTurnipVulkan` call
   `#ifdef`-ed out and always falls back to `dlopen("libvulkan.so")` — **the Vulkan checker
   reports the system driver's capabilities, not Turnip's.** That undercuts using it as a
   pre-filter (Q3) and means users are shown misleading results today. The fix is a one-line
   move, but it changes what existing users see, so it belongs in its own reviewed PR rather
   than being folded into this work. The `gl_probe` module added in Phase 1a places its guard
   correctly.
5. **`load_vulkan()` accepts a Turnip that has no device — Zink then segfaults.** Measured on
   an Adreno 830 (see `devices.md`): `loadTurnipVulkan` returns non-NULL, `egl_bridge.c:97`
   treats that as success and exports `VULKAN_PTR`, and Mesa dies inside
   `OSMesaCreateContextAttribs` because the driver enumerates zero physical devices
   (`VK_ERROR_INITIALIZATION_FAILED`). Every Zink-based renderer should be expected to
   hard-crash on that hardware with no diagnostic. The fix mirrors what the probe now does:
   enumerate a physical device before accepting Turnip, and fall back to the system driver
   otherwise. Note this is a *different* bug from #4 and is user-visible today.

## Phase 0 acceptance

All five questions answered. No code written. Next step is **Phase 1a** (native probe), and it
should start by copying the `vulkan_check` module wiring in `Android.mk` and the
`DRIVER_PATH` → `loadTurnipVulkan` → `VULKAN_PTR` sequence from `driver_helper.c`.
