# Desktop-GL device results

> ### ⚠️ Superseded in part — read `findings.md` first (2026-08-09, later the same day)
>
> Everything below is accurate **as probe data**, but the probe renders **offscreen** (a 4×4 OSMesa
> buffer read back with `glReadPixels`) and never presents a frame to the display. In-game testing
> afterwards showed that **Turnip 26.1.6 scrambles presentation on Adreno 830** — a 64×16 tiled
> image scanned out as linear — while the *same GL stack* on the proprietary Qualcomm Vulkan driver
> renders perfectly.
>
> So "M1 green on Turnip" means *draw correctness*, not *a usable screen*. The current working
> configuration deliberately uses the **system Vulkan driver**, not Turnip. See `findings.md` §4.2.
>
> This is a limitation of the probe's design, now a documented finding rather than an assumption.

Measured output of the GL probe (`docs/glprobe-schema.md`). Add a row and a
section per device; paste the raw JSON so results stay comparable as Mesa/Turnip change.

To capture a result:

```
./gradlew :ZalithLauncher:connectedDebugAndroidTest \
    -Darch=arm64 \
    -Pandroid.testInstrumentationRunnerArguments.class=com.movtery.zalithlauncher.utils.device.GLProbeDeviceTest
adb logcat -d -s GLProbeDevice:I GLProbeNative:I
```

| Device | SoC / GPU | Android | Turnip usable | GL version | Voxy verdict | Representative |
|---|---|---|---|---|---|---|
| AYN Odin 3 | Snapdragon 8 Elite (SM8750) / **Adreno 830** | 15 (API 35) | ❌ bundled: loads, 0 devices | 4.6 core (Mesa 23.0.4) | ✅ supported | ❌ system driver |
| AYN Odin 3 | same, with **Turnip Mesa 26.1.6** | 15 (API 35) | ✅ Vulkan 1.4.354 | 4.6 core (Mesa 23.0.4) | ✅ supported | ✅ **yes** |

---

## AYN Odin 3 — Adreno 830 (2026-08-09)

**Headline: the hardware is fully capable, but the bundled Turnip cannot drive it.**

Zink reached **OpenGL 4.6 core**, advertised **all six** extensions Voxy requires, compiled
both the GLSL 460 `gl_DrawID` vertex shader and the 430 compute shader, and **passed the
end-to-end draw test** — a compute shader generated an indirect command plus a count, and
`glMultiDrawElementsIndirectCount` consumed both to draw correctly into an FBO. That is
Voxy's exact draw path, working.

The catch: this was measured on the **system Qualcomm Vulkan driver**, not Turnip
(`representative: false`). The bundled Turnip loads and then enumerates zero devices.

### The Turnip failure

```
Turnip loaded (loader=0xe754981c82fd5983)
Turnip loaded but exposes no usable device (no Vulkan physical device (VkResult -3, count 0))
```

`VkResult -3` is `VK_ERROR_INITIALIZATION_FAILED`. The bundled `libvulkan_freedreno.so`
does not recognise the a8xx GPU — unsurprising, since the bundled Mesa is 23.0.4 and
Adreno 8xx support landed in Mesa considerably later.

### ⚠️ This is a live crash in the launcher, not just a probe problem

`egl_bridge.c:load_vulkan()` treats a **non-NULL return from `loadTurnipVulkan` as success**
and commits to it. On this device that call succeeds, so the launcher exports a `VULKAN_PTR`
for a driver with no device, and Mesa/Zink then dereferences NULL inside
`OSMesaCreateContextAttribs`. An early version of this probe reproduced exactly that:

```
signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x78
  #00 libOSMesa_8.so
  #01 libOSMesa_8.so (OSMesaCreateContextAttribs+560)
```

So **any Zink-based renderer in Zalith should be expected to hard-crash on Adreno 830**, with
no diagnostic. Worth fixing upstream independently of this plan: `load_vulkan()` should
enumerate a physical device before accepting Turnip, and fall back to the system driver
otherwise. The probe now does exactly that (`query_vulkan_device`), which is why it
degrades to a useful report instead of a segfault.

### What this means for Voxy on this device

- Today: **not usable via the launcher's Zink path** — it crashes before rendering anything.
- With a **newer Turnip** (community driver plugin, Mesa 25.x-era): likely fine. Everything
  Voxy needs is already present through Zink on this hardware; only the Vulkan driver is the
  blocker.
- The Adreno 830 result also suggests the plan's "8xx needs a community driver plugin" note
  is right, and that the driver-plugin path should be part of the Phase 2 UX, not an
  afterthought.

### Notable capability details

- `GL_NVX_gpu_memory_info: true` — Zink advertises it here, so Voxy's `canQueryGpuMemory`
  would be **true** on this stack. (The plan assumed it would be absent off NVIDIA.)
- `GL_KHR_shader_subgroup: false`, `GL_NV_mesh_shader: false` — both optional; Voxy falls back.
- `GL_ARB_sparse_buffer: true`, `GL_ARB_gpu_shader_int64: true`.
- `maxShaderStorageBlockSize = 2147483647` (INT32_MAX), `maxComputeWorkGroupSize = [1024,1024,1024]`,
  220 extensions total.

### `MESA_GL_VERSION_OVERRIDE` made no difference here

Both probe runs — with and without the override — produced byte-identical capability output.
On this stack Mesa reports 4.6 honestly, so the launcher's unconditional override is a no-op.
That does **not** retire the concern from `launcher-internals.md`: the override still hides the truth on any
device where the driver backs less than it claims. It just means this device is not one of them.

### Raw report (honest run, no version override)

```json
{"schemaVersion":3,"vulkan":{"turnipRequested":true,"turnipLoaded":false,"source":"system","turnipFailure":"no Vulkan physical device (VkResult -3, count 0)"},"versionOverrideApplied":false,"vulkanDevice":{"usable":true,"deviceCount":1,"name":"Adreno (TM) 830","apiVersion":"1.3.284","driverVersion":2150760520,"vendorID":20803,"deviceID":1141178368,"failure":null},"probeStatus":"ok","error":null,"context":{"requestedMajor":4,"requestedMinor":6,"coreProfileRequested":true},"strings":{"vendor":"Mesa","renderer":"zink (Adreno (TM) 830)","version":"4.6 (Core Profile) Mesa 23.0.4 (git-37c5c769a7)","glslVersion":"4.60"},"versionParsed":{"major":4,"minor":6},"extensions":{"required":{"GL_ARB_indirect_parameters":true,"GL_ARB_shader_draw_parameters":true,"GL_ARB_buffer_storage":true,"GL_ARB_direct_state_access":true,"GL_ARB_compute_shader":true,"GL_ARB_shader_image_load_store":true},"optional":{"GL_ARB_sparse_buffer":true,"GL_ARB_gpu_shader_int64":true,"GL_KHR_shader_subgroup":false,"GL_NV_mesh_shader":false,"GL_NV_representative_fragment_test":false,"GL_NVX_gpu_memory_info":true},"totalCount":220},"procs":{"glMultiDrawElementsIndirectCount":true,"glMultiDrawElementsIndirectCountARB":true,"glMultiDrawElementsIndirect":true,"glDispatchComputeIndirect":true,"glCreateBuffers":true,"glNamedBufferStorage":true,"glBindTextureUnit":true,"glBufferStorage":true,"glMemoryBarrier":true},"limits":{"maxShaderStorageBlockSize":2147483647,"shaderStorageBufferOffsetAlignment":64,"maxComputeWorkGroupInvocations":1024,"maxComputeShaderStorageBlocks":16,"maxComputeWorkGroupCount":[65535,65535,65535],"maxComputeWorkGroupSize":[1024,1024,1024]},"shaders":{"vertex460DrawId":{"compiled":true,"log":null},"compute430Indirect":{"compiled":true,"log":null}},"drawTest":{"run":true,"passed":true,"detail":"compute-generated MDIC draw verified"},"voxy":{"compute":true,"indirectParameters":true,"allRequiredExtensions":true,"depthSamplerSelfTestApplies":false,"supported":true}}
```

---

## AYN Odin 3 with a rebuilt Turnip (Mesa 26.1.6) — M1 closed

Rebuilding Turnip from Mesa 26.1.6 for arm64/KGSL (recipe: `turnip-build.md`) fixes it
outright. Same device, same Mesa/Zink, only the Vulkan driver swapped:

| | bundled Turnip (Mesa 23.x) | Turnip Mesa 26.1.6 |
|---|---|---|
| Turnip usable | ❌ 0 devices (`VkResult -3`) | ✅ `Adreno (TM) 830` |
| Vulkan API | — (fell back to system 1.3.284) | **1.4.354** |
| `vulkan.source` | `system` | **`turnip`** |
| `representative` | ❌ false | ✅ **true** |
| GL version | 4.6 core | 4.6 core |
| Required extensions | 6/6 | 6/6 |
| Draw test | ✅ passed | ✅ **passed** |
| Voxy verdict | ✅ supported (not representative) | ✅ **supported** |

**This is the shipping configuration working.** Zink on Turnip, desktop GL 4.6, every
extension Voxy's hard gate requires, and the compute →
`glMultiDrawElementsIndirectCount` → `gl_DrawID` path verified end to end.

Capability output was otherwise **identical** between the two drivers (220 extensions, same
limits, same optional-extension set), which is a useful result in itself: the GL-level
capabilities here come from Mesa/Zink, and the Vulkan driver decides only whether any of it
runs at all.

### Raw report (Turnip Mesa 26.1.6)

```json
{"schemaVersion":3,"vulkan":{"turnipRequested":true,"turnipLoaded":true,"source":"turnip","turnipFailure":null},"versionOverrideApplied":false,"vulkanDevice":{"usable":true,"deviceCount":1,"name":"Adreno (TM) 830","apiVersion":"1.4.354","driverVersion":109056006,"vendorID":20803,"deviceID":1141178368,"failure":null},"probeStatus":"ok","error":null,"context":{"requestedMajor":4,"requestedMinor":6,"coreProfileRequested":true},"strings":{"vendor":"Mesa","renderer":"zink (Adreno (TM) 830)","version":"4.6 (Core Profile) Mesa 23.0.4 (git-37c5c769a7)","glslVersion":"4.60"},"versionParsed":{"major":4,"minor":6},"extensions":{"required":{"GL_ARB_indirect_parameters":true,"GL_ARB_shader_draw_parameters":true,"GL_ARB_buffer_storage":true,"GL_ARB_direct_state_access":true,"GL_ARB_compute_shader":true,"GL_ARB_shader_image_load_store":true},"optional":{"GL_ARB_sparse_buffer":true,"GL_ARB_gpu_shader_int64":true,"GL_KHR_shader_subgroup":false,"GL_NV_mesh_shader":false,"GL_NV_representative_fragment_test":false,"GL_NVX_gpu_memory_info":true},"totalCount":220},"procs":{"glMultiDrawElementsIndirectCount":true,"glMultiDrawElementsIndirectCountARB":true,"glMultiDrawElementsIndirect":true,"glDispatchComputeIndirect":true,"glCreateBuffers":true,"glNamedBufferStorage":true,"glBindTextureUnit":true,"glBufferStorage":true,"glMemoryBarrier":true},"limits":{"maxShaderStorageBlockSize":2147483647,"shaderStorageBufferOffsetAlignment":64,"maxComputeWorkGroupInvocations":1024,"maxComputeShaderStorageBlocks":16,"maxComputeWorkGroupCount":[65535,65535,65535],"maxComputeWorkGroupSize":[1024,1024,1024]},"shaders":{"vertex460DrawId":{"compiled":true,"log":null},"compute430Indirect":{"compiled":true,"log":null}},"drawTest":{"run":true,"passed":true,"detail":"compute-generated MDIC draw verified"},"voxy":{"compute":true,"indirectParameters":true,"allRequiredExtensions":true,"depthSamplerSelfTestApplies":false,"supported":true}}
```

### Verified through the production driver-plugin path

The same driver, packaged as a driver plugin APK (`turnip-plugin/`) and installed normally,
is discovered by the launcher's own `PluginLoader` and works through the real `DRIVER_PATH`
mechanism — no launcher code changes, no side-loading of files into the app:

```
discovered 2 driver(s):
  id=default turnip                             name=Turnip                isLauncher=true
  id=com.movtery.zalithlauncher.driver.turnip   name=Turnip (Mesa 26.1.6)  isLauncher=false

Probing via driver plugin: Turnip (Mesa 26.1.6)
  vulkan.source   = turnip
  representative  = true
  vkDevice        = Adreno (TM) 830 api=1.4.354
  GL_VERSION      = 4.6 (Core Profile) Mesa 23.0.4
  missing required= []
  drawTest        = passed=true
  VOXY SUPPORTED  = true
```

So the user-facing fix for Adreno 8xx today is: **install the driver plugin, select it in
Settings → Renderer → Vulkan driver.** Selecting the *built-in* Turnip on this device still
crashes, per the bug above.

### Consequences

1. **Adreno 8xx needs a newer Turnip than Zalith bundles.** Updating the bundled
   `libvulkan_freedreno.so`, or shipping an 8xx driver plugin, is the single change that
   unblocks this GPU generation.
2. The launcher's crash on this device (above) remains worth fixing regardless — a driver
   that loads with zero devices should be rejected, not committed to.
3. The GL-level Voxy verdict does **not** depend on the Turnip version, so the earlier
   system-driver measurement was a sound predictor. The probe's `representative` flag
   correctly distinguished "true of this hardware" from "true of this configuration".

## Milestone status

**M1 — met**, on an Adreno 830 with a rebuilt Turnip (Mesa 26.1.6): all hard-gate rows green
on the real Zink + Turnip configuration, `representative: true`, end-to-end draw test passed.
Not yet reproduced on Adreno 6xx/7xx, where the *bundled* Turnip is expected to work as-is —
still worth confirming, since those are the common devices.

**M2/M3 remain open and cannot be closed by any probe**: they require actually running
Minecraft with Fabric + Sodium + Iris + Voxy and observing LODs, then shader-pack rendering
and thermals over time.

**Update (same day, in-game testing):** M2 is still **not** met. Minecraft now renders correctly at
desktop GL 4.6 through a self-built Kopper Zink (Mesa 25.0.7 fork) and Voxy's capability gate
passes, but Voxy dies in a native JVM crash while compiling its MDIC shaders. Four earlier
blockers were found and fixed on the way there (Voxy's `catch (Exception)` bug, Turnip's a8xx
tiling, RocksDB's missing Android natives, and a 4 GiB geometry-buffer request). Full account and
next steps in `findings.md`.
