# GL Probe report schema (v4)

Output contract for the desktop-GL capability probe.

| | |
|---|---|
| Producer | `ZalithLauncher/src/main/jni/glprobe/gl_probe.c` (native module `gl_probe`) |
| Consumer | `utils/device/GLProbe.kt` → `GLProbeReport` |
| Tests | `src/test/.../utils/device/GLProbeReportTest.kt` |
| Version constants | `ZL_GLPROBE_SCHEMA_VERSION` (C) / `GL_PROBE_SCHEMA_VERSION` (Kotlin) |

**Change both version constants together, and update the test samples, whenever a
field is added, removed or retyped.** The Kotlin side treats a mismatched
`schemaVersion` as "report from a different build" rather than trying to read it.

---

## Guarantees

1. **The probe always emits a structurally valid document.** Every failure path
   still produces `{"schemaVersion":…,"probeStatus":…}`, so the UI never handles
   a null or a partial parse. The only exception is allocation failure, which
   emits a fixed `probeStatus:"error"` literal.
2. **Every field is optional on the consumer side.** `GLProbeReport` defaults
   each field, so a truncated report degrades instead of throwing.
3. **Strings are escaped**, including control bytes (`\u00XX`). Driver info logs
   routinely contain quotes, newlines and tabs.

## Two things that are easy to get wrong

**The verdict comes from extension strings, not from `procs`.** Mesa returns a
non-NULL pointer from `OSMesaGetProcAddress` for entry points it was *compiled*
with, regardless of whether the running driver advertises them — so `procs`
alone yields false positives. Voxy reaches these functions via LWJGL, which only
populates its pointer table for extensions present in the advertised set. The
`extensions.required` block is therefore authoritative; `procs` is triage detail.

**`versionOverrideApplied` decides whether `strings.version` means anything.**
The launcher sets `MESA_GL_VERSION_OVERRIDE=4.6` unconditionally for non-GL4ES
renderers (`GameLauncher.kt`), which forces the version string to 4.6 whether or
not the driver backs it. The probe clears it by default, so a default report's
version is the driver's honest answer. When `versionOverrideApplied` is `true`,
**do not present `strings.version` as evidence of anything.**

---

## Fields

### Top level

| Field | Type | Notes |
|---|---|---|
| `schemaVersion` | int | Always present. Compare against `GL_PROBE_SCHEMA_VERSION`. |
| `probeStatus` | string | `ok` \| `no_vulkan` \| `no_vulkan_device` \| `no_mesa` \| `no_context` \| `error`. Only `ok` guarantees the GL blocks below. |
| `error` | string\|null | Human-readable failure cause; `null` when `probeStatus` is `ok`. |
| `vulkan` | object | Which Vulkan driver Zink ran on, and why Turnip was rejected if it was. |
| `vulkanDevice` | object | The physical device behind that driver. |
| `vulkanFeatures` | object | Vulkan 1.0 core feature bits queried from that physical device. |
| `versionOverrideApplied` | bool | See above. |
| `context` | object | Which context the ladder actually produced. |
| `strings` | object | `GL_VENDOR` / `GL_RENDERER` / `GL_VERSION` / `GL_SHADING_LANGUAGE_VERSION`. |
| `versionParsed` | object | `major`/`minor` parsed from `GL_VERSION`; `0`/`0` if unparseable. |
| `extensions` | object | `required` / `optional` maps plus `totalCount`. |
| `procs` | map<string,bool> | Entry-point resolution. Secondary evidence only. |
| `limits` | object | SSBO and compute limits. |
| `shaders` | object | Compilation of the two shapes Voxy actually uses. |
| `drawTest` | object | End-to-end mini-Voxy draw. |
| `voxy` | object | The verdict. |

### `vulkan`

| Field | Type | Notes |
|---|---|---|
| `turnipRequested` | bool | True when a driver dir and cache dir were supplied. |
| `turnipLoaded` | bool | True only when Turnip was loaded **and** exposed a usable device. |
| `source` | string | `turnip` \| `system` \| `none` — which driver the GL results below were actually measured on. |
| `turnipFailure` | string\|null | Set when Turnip loaded but was rejected, e.g. `no Vulkan physical device (VkResult -3, count 0)`. |

**`source` must be interpreted together with the GPU identity.**
On this Mali-focused branch, the probe deliberately loads Android's system Vulkan loader;
that is the expected path when no compatible custom Vulkan driver is selected. For a Mali
physical device, `system` is therefore representative of the launcher configuration.
On Adreno, the expected custom path may be Turnip; a `system` fallback is diagnostic but
not representative of a Turnip-configured launch. `GLProbeReport.isRepresentative` checks
the source and physical-device name instead of assuming one driver path fits every GPU.

Turnip is a Qualcomm/Adreno driver, not a Mali driver. This probe does not attempt to load
Turnip on Mali.

### `vulkanDevice`

| Field | Type | Notes |
|---|---|---|
| `usable` | bool | False means the driver enumerated **zero** physical devices. |
| `deviceCount` | int | Physical devices reported. |
| `name` / `apiVersion` | string\|null | e.g. `Adreno (TM) 830`, `1.3.284`. |
| `driverVersion` / `vendorID` / `deviceID` | int | Raw Vulkan properties. |
| `failure` | string\|null | Why enumeration failed. |

This check exists because of a real crash. On an Adreno 830 the bundled Turnip loads
successfully and then enumerates no device; handing that to Mesa segfaults inside
`OSMesaCreateContextAttribs`, which cannot be caught in-process. The probe therefore
verifies a device **before** initialising Zink and stops with `no_vulkan_device` instead.
See `devices.md`.

### `vulkanFeatures`

| Field | Type | Notes |
|---|---|---|
| `fillModeNonSolid` | bool | The selected physical device's `VkPhysicalDeviceFeatures.fillModeNonSolid` value. |
| `shaderClipDistance` | bool | The selected physical device's `VkPhysicalDeviceFeatures.shaderClipDistance` value. |

These are queried values, not enabled-device features and not promises that Zink or Voxy
will use them. A false value means the Vulkan driver reports the feature unavailable.
When `vulkanDevice.usable` is false, both values are emitted as false and should not be
interpreted as a successful feature query.

### `context`

| Field | Type | Notes |
|---|---|---|
| `requestedMajor` / `requestedMinor` | int | First rung of the ladder `4.6 → 4.5 → 4.3 → 3.3` that succeeded. `0` means the core path failed entirely and a legacy compatibility context was used. |
| `coreProfileRequested` | bool | False for that legacy fallback. |

Note this is the context the probe *asked for*; `versionParsed` is what the
driver reports. They can differ, and a gap between them is diagnostic.

### `extensions.required`

These six extensions are useful compatibility diagnostics, but **they are not all
queried by Voxy 0.2.18-beta's startup support gate**. They describe the broader
OpenGL feature surface used by Voxy's rendering implementation. The exact startup
gate reads two LWJGL function pointers (see `voxy` below):

- `glDispatchComputeIndirect != 0` (`compute`)
- `glMultiDrawElementsIndirectCountARB != 0` (`indirectParameters`)

The AMD/Radeon broken-depth-sampler self-test is a third conditional gate. Voxy
only runs it when the GL vendor string identifies AMD/Radeon; it is not applied
to the Mali-G57/Mesa Zink vendor path.

### `extensions.optional`

Voxy has working fallbacks for all of these; reported for triage and for
explaining performance differences between devices:

`GL_ARB_sparse_buffer`, `GL_ARB_gpu_shader_int64`, `GL_KHR_shader_subgroup`,
`GL_NV_mesh_shader`, `GL_NV_representative_fragment_test`, `GL_NVX_gpu_memory_info`

`GL_NVX_gpu_memory_info` governs Voxy's `canQueryGpuMemory`. Do not assume it is absent
off NVIDIA: Zink advertised it on an Adreno 830 (see `devices.md`). Read the value, don't
predict it.

### `limits`

| Field | Type |
|---|---|
| `maxShaderStorageBlockSize` | long (queried with `glGetInteger64v`) |
| `shaderStorageBufferOffsetAlignment` | int |
| `maxComputeWorkGroupInvocations` | int |
| `maxComputeShaderStorageBlocks` | int |
| `maxComputeWorkGroupCount` | int[3] |
| `maxComputeWorkGroupSize` | int[3] |

### `shaders`

`vertex460DrawId` — a `#version 460 core` vertex shader reading `gl_DrawID`.
`compute430Indirect` — a `#version 430 core` compute shader writing an indirect
command through an SSBO.

Each is `{compiled: bool, log: string|null}`. `log` is null on success and
carries the driver's info log on failure — the single most useful thing to paste
into a bug report.

### `drawTest`

The gold-standard check: a compute shader fills an indirect command buffer and a
count, then `glMultiDrawElementsIndirectCount` consumes both to draw into a 4×4
FBO, and one pixel is read back. Passing means Voxy's actual draw pattern works
end to end — something no amount of string inspection can establish.

| Field | Type | Notes |
|---|---|---|
| `run` | bool | False when the caller passed `runDrawTest = false`. |
| `passed` | bool | Meaningless when `run` is false. |
| `detail` | string\|null | Verification note, or the precise failure (GL error code, shader log, pixel read back). |

### `voxy`

Mirrors `VoxyClient.systemSupported`.

| Field | Type | Notes |
|---|---|---|
| `compute` | bool | Voxy's `glDispatchComputeIndirect` function pointer is non-zero. |
| `indirectParameters` | bool | Voxy's `glMultiDrawElementsIndirectCountARB` function pointer is non-zero. |
| `allRequiredExtensions` | bool | Probe-side summary of the six diagnostic extensions; not part of Voxy's own startup gate. |
| `depthSamplerSelfTestApplies` | bool | Whether `GL_VENDOR` contains `amd`/`radeon`. Voxy only runs its broken-depth-sampler self-test for those vendors. |
| `supported` | bool | Voxy's actual verdict: `compute && indirectParameters && !hasBrokenDepthSampler`. The optional probe draw test is a separate, stronger validation. |

---

## Example — measured on an AYN Odin 3 (Adreno 830)

Real output, not illustrative. Note `vulkan.source: "system"`: Turnip loaded but exposed no
device, so the probe fell back and the GL results below do **not** represent the launcher's
shipping configuration. Full analysis in `devices.md`.

```json
{"schemaVersion":3,"vulkan":{"turnipRequested":true,"turnipLoaded":false,"source":"system","turnipFailure":"no Vulkan physical device (VkResult -3, count 0)"},"versionOverrideApplied":false,"vulkanDevice":{"usable":true,"deviceCount":1,"name":"Adreno (TM) 830","apiVersion":"1.3.284","driverVersion":2150760520,"vendorID":20803,"deviceID":1141178368,"failure":null},"probeStatus":"ok","error":null,"context":{"requestedMajor":4,"requestedMinor":6,"coreProfileRequested":true},"strings":{"vendor":"Mesa","renderer":"zink (Adreno (TM) 830)","version":"4.6 (Core Profile) Mesa 23.0.4 (git-37c5c769a7)","glslVersion":"4.60"},"versionParsed":{"major":4,"minor":6},"extensions":{"required":{"GL_ARB_indirect_parameters":true,"GL_ARB_shader_draw_parameters":true,"GL_ARB_buffer_storage":true,"GL_ARB_direct_state_access":true,"GL_ARB_compute_shader":true,"GL_ARB_shader_image_load_store":true},"optional":{"GL_ARB_sparse_buffer":true,"GL_ARB_gpu_shader_int64":true,"GL_KHR_shader_subgroup":false,"GL_NV_mesh_shader":false,"GL_NV_representative_fragment_test":false,"GL_NVX_gpu_memory_info":true},"totalCount":220},"procs":{"glMultiDrawElementsIndirectCount":true,"glMultiDrawElementsIndirectCountARB":true,"glMultiDrawElementsIndirect":true,"glDispatchComputeIndirect":true,"glCreateBuffers":true,"glNamedBufferStorage":true,"glBindTextureUnit":true,"glBufferStorage":true,"glMemoryBarrier":true},"limits":{"maxShaderStorageBlockSize":2147483647,"shaderStorageBufferOffsetAlignment":64,"maxComputeWorkGroupInvocations":1024,"maxComputeShaderStorageBlocks":16,"maxComputeWorkGroupCount":[65535,65535,65535],"maxComputeWorkGroupSize":[1024,1024,1024]},"shaders":{"vertex460DrawId":{"compiled":true,"log":null},"compute430Indirect":{"compiled":true,"log":null}},"drawTest":{"run":true,"passed":true,"detail":"compute-generated MDIC draw verified"},"voxy":{"compute":true,"indirectParameters":true,"allRequiredExtensions":true,"depthSamplerSelfTestApplies":false,"supported":true}}
```

## Example — Turnip loaded but unusable

The case that used to crash the process:

```json
{
  "schemaVersion": 3,
  "vulkan": {
    "turnipRequested": true, "turnipLoaded": true, "source": "turnip",
    "turnipFailure": "no Vulkan physical device (VkResult -3, count 0)"
  },
  "vulkanDevice": {
    "usable": false, "deviceCount": 0, "name": null, "apiVersion": null,
    "failure": "no Vulkan physical device (VkResult -3, count 0)"
  },
  "probeStatus": "no_vulkan_device",
  "error": "the turnip Vulkan driver exposes no usable device (...); Zink cannot run on it"
}
```

## Calling the probe

```kotlin
val report = GLProbe.probe(
    driverDir = DriverPluginManager.getDriver().path,  // DRIVER_PATH: a *directory*
    nativeDir = PathManager.DIR_NATIVE_LIB,            // where Mesa lives
    cacheDir  = tempDir.absolutePath,
    // driverLibName = null           — defaults to libvulkan_freedreno.so
    // applyVersionOverride = false   — keep the honest reading
    // runDrawTest = true
)
```

⚠️ `driverDir` and `driverLibName` are distinct, and mixing them up fails silently:
`loadTurnipVulkan`'s first argument is the driver **library**, its second the **directory**
used for the linker namespace. Passing a directory as the library makes `linker_ns_dlopen`
try to dlopen a directory and return NULL, which looks exactly like "this device has no
Turnip". That cost a debugging cycle during Phase 1a.

`mesaLibName` defaults to `libOSMesa_8.so` (the bundled Mesa 23.0.4). Pass an
absolute path to probe a different Mesa build.

**Run this in a separate process.** Unlike the Vulkan checker, the probe creates
a real GL context and compiles shaders, so a driver fault takes down whatever
process it runs in. See `launcher-internals.md` Q4.
