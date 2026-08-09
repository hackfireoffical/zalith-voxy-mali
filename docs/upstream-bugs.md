# Upstream bug reports (ready to file)

Three distinct, independently reproducible bugs found while getting Voxy running on an
Adreno 830. Each is written to be pasted more or less as-is. None depends on the others.

Test system for all three:
**AYN Odin 3 — Snapdragon 8 Elite (SM8750), Adreno 830, Android 15 (API 35), arm64.**

---

## 1. Voxy — `catch (Exception)` misses `UnsatisfiedLinkError`, killing the game on Android/musl

**Project:** MCrcortex/voxy · **Affects:** 0.2.16-beta, 0.2.18-beta (probably all current) · **Severity:** fatal on any non-glibc system

### Summary

`ThreadUtils` loads `libc.so.6` to resolve `sched_setaffinity`. That soname is glibc-specific and
does not exist on Android (Bionic) or musl. The load is guarded, but with `catch (Exception)` —
while LWJGL raises `UnsatisfiedLinkError`, which extends `Error`, not `Exception`. The guard misses
it, the exception escapes the static initialiser, and the game dies during `Minecraft.<init>`.

### Evidence

```
java.lang.UnsatisfiedLinkError: Failed to dynamically load library: libc.so.6(error = null)
    at org.lwjgl.system.linux.LinuxLibrary.loadLibrary(LinuxLibrary.java:34)
    at org.lwjgl.system.APIUtil.apiCreateLibrary(APIUtil.java:128)
    at me.cortex.voxy.common.util.ThreadUtils.<clinit>(ThreadUtils.java:30)
    at net.minecraft.client.Minecraft.handler$bhh000$voxy$injectInitWindow(Minecraft.java:7662)
```

Bytecode of `ThreadUtils.<clinit>` (0.2.18-beta):

```
Exception table:
   from  to  target  type
     88 101     104  Class java/lang/Exception      <-- should be java/lang/Throwable
```

Every *other* exception table in that same class already catches `Throwable`, so this looks like an
oversight rather than a deliberate choice. The handler's intent is clearly to tolerate failure — it
logs and leaves `schedSetaffinity = 0`.

### Fix

Catch `Throwable` (or `LinkageError`) around the `apiCreateLibrary` call. One word.

### Notes for whoever fixes it

Patching the exception table alone is **not** sufficient if you are hex-editing a release jar: the
`StackMapTable` records the handler's stack type too, and a mismatch gives
`VerifyError: Stack map does not match the one at exception handler 104` at class load. Both must
change. (Recompiling from source obviously handles this automatically.)

Verified locally: with both edits, Voxy loads on Android, logs the `libc.so.6` failure, and
continues normally. The only consequence is that thread affinity is not set.

---

## 2. ~~Mesa/Turnip — Adreno 830 (a8xx) presents a tiled image as linear~~ — **RETRACTED, DO NOT FILE**

> ⚠️ **This report is withdrawn.** The tiling was not a Turnip WSI bug. It was caused by our own
> Mesa build flags (`-Dandroid-stub=true -Dplatform-sdk-version=30`) compiling out every gralloc
> metadata backend, so `u_gralloc_fallback` handed Turnip `DRM_FORMAT_MOD_INVALID` and Turnip chose
> its own tiled layout. Forcing `DRM_FORMAT_MOD_LINEAR` makes Turnip present correctly with no
> `TU_DEBUG` flags. Full diagnosis in `findings.md` §4.5.
>
> The single-variable reproduction below is *accurate as an observation* and is kept for the
> record — it is a good example of a swap test that isolates the right symptom and still points at
> the wrong culprit, because swapping the Vulkan driver also swaps which WSI decides the layout.
>
> **What is still worth reporting upstream** is much narrower: on a8xx with QtiMapper5,
> `u_gralloc_fallback`'s freedreno `'gmsm'` magic-word heuristic does not match (observed
> `magic=0x00000000`), so the modifier silently stays `MOD_INVALID` and the caller gets no
> diagnostic. A warning there would have saved this entire detour. That report still needs writing.

**Project:** mesa/mesa · **Component:** freedreno/turnip, Android WSI · **Affects:** Mesa 26.1.6 · **Severity:** unusable output

### Summary

On Adreno 830, an OpenGL application running on Zink over Turnip produces a scrambled image: the
framebuffer is laid out in **64×16 pixel blocks** (at 4 B/px = 256 B × 16 lines, Adreno's tiled
layout) but scanned out as if linear. Rendering itself is correct — geometry, colours and the
coarse image are all right, only the memory layout of the presented buffer is wrong.

Substituting the vendor's proprietary Vulkan driver, with **everything else identical**, renders
perfectly. That is the whole reproduction: one variable.

### Reproduction

Android launcher of the PojavLauncher family (Zalith Launcher 2), Kopper Zink + Minecraft:

| Vulkan driver | GL context | Result |
|---|---|---|
| Turnip (Mesa 26.1.6, built for arm64 Android, `-Dfreedreno-kmds=kgsl`) | 4.6 compat | 64×16 tiling, shredded |
| Qualcomm proprietary | 4.6 compat | correct |

In that launcher the switch is the env var `POJAV_ZINK_PREFER_SYSTEM_DRIVER=1`.

### What was ruled out

- **Not the GL side.** Identical artifact with three different Mesa GL builds: 23.0.4, 25.0.7 and
  26.1.6 (Kopper Zink for Android).
- **Not UBWC compression alone.** `TU_DEBUG=noubwc` fixes the *colours* — the image becomes clearly
  recognisable — but the 64×16 row shredding remains. So compression and tiling are separable, and
  only compression responds to that flag.
- **Not the binning/resolve path.** `TU_DEBUG=sysmem`, `nolrz` and combinations change nothing.
- **Not gralloc availability.** The same fallback gralloc path is used in the working
  (proprietary-driver) configuration.

### Measurement

Autocorrelation of the presented frame's row means:

```
vertical periods:   16 (0.84), 32 (0.66), 48 (0.54), 64 (0.44)
horizontal periods: 64 (0.37), 128 (0.26), 192 (0.19)
```

### Additional context

The surface is created through `vkCreateAndroidSurfaceKHR`, i.e. the standard Vulkan Android WSI
path, so swapchain image layout is the driver's responsibility.

Adreno 830 support is recent (`freedreno_devices.py` lists chip ids `0xffff44050000` and KGSL
`0x44050001`); Mesa 25.0.7 has no a8xx support at all, so this could not be bisected against an
older Turnip on this hardware.

---

## 3. Zalith Launcher 2 — two Turnip-related defects

**Project:** ZalithLauncher/ZalithLauncher2 · **Affects:** 2.4.10 and current `main` (`78bdf92`)

### 3a. `load_vulkan()` accepts a Turnip that exposes no device → hard crash, no diagnostic

`jni/egl_bridge.c:load_vulkan()` treats any non-NULL return from `loadTurnipVulkan()` as success and
exports `VULKAN_PTR`. On Adreno 830 the bundled Turnip **loads cleanly and then enumerates zero
physical devices** (`vkEnumeratePhysicalDevices` → `VK_ERROR_INITIALIZATION_FAILED`, count 0). Mesa
then dereferences NULL inside `OSMesaCreateContextAttribs`:

```
signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x78
  #01 libOSMesa_8.so (OSMesaCreateContextAttribs+560)
```

So **every Zink-based renderer hard-crashes on Adreno 8xx with no message**, because the bundled
Turnip predates a8xx support.

**Suggested fix:** after `loadTurnipVulkan()`, create a throwaway `VkInstance` and require at least
one physical device before committing; otherwise fall back to the system loader (which
`load_vulkan()` already does when Turnip fails to load at all). A working driver plugin — Turnip
built from Mesa 26.1.6 — resolves it for users in the meantime.

### 3b. `vulkan_check` is built without `ADRENO_POSSIBLE`, so it never tests Turnip

In `jni/Android.mk`:

```make
include $(CLEAR_VARS)
LOCAL_MODULE := vulkan_check
LOCAL_SRC_FILES := vulkan_checker.c
include $(BUILD_SHARED_LIBRARY)      # <-- module is built HERE

ifeq ($(TARGET_ARCH_ABI),arm64-v8a)  # <-- too late, and discarded by the next CLEAR_VARS
LOCAL_CFLAGS += -DADRENO_POSSIBLE
endif
```

`vulkan_checker.c` guards its `loadTurnipVulkan()` call with `#ifdef ADRENO_POSSIBLE`, so the flag
never applies and the checker always falls back to `dlopen("libvulkan.so")`. **The Vulkan checker
therefore reports the system driver's capabilities, not Turnip's** — misleading for users, and it
means the check cannot be used to predict whether Turnip will work.

**Fix:** move the `ifeq` block above `include $(BUILD_SHARED_LIBRARY)`. Note this changes what
existing users are shown, so it deserves its own reviewed change.
