# Mali port investigation

Status: **Phase 0 — capability discovery. No Mali or MobileGlues support is verified yet.**

Target device: Redmi Note 12S, MediaTek Helio G96, Mali-G57 MC2, Android 15, Zalith Launcher 2. Renderer paths under investigation: Kopper Zink (system Vulkan) and MobileGlues.

## Important architecture correction

Voxy does not inherently require an Adreno GPU. Its hard gate is a set of desktop OpenGL capabilities, including compute shaders and indirect drawing. The existing Android stack in this repository is Adreno-only because it supplies Mesa Turnip, which is Mesa's Freedreno Vulkan driver for Qualcomm Adreno GPUs.

We should **not** try to make Turnip drive Mali. The first experiment should determine whether the existing Kopper Zink build can use the Mali device's Android system Vulkan driver. Zink translates OpenGL to Vulkan; it is not itself an Adreno-only renderer.

The original Adreno path must remain intact. Mali support should be an additional path, not a replacement.

## MobileGlues is a separate renderer target

MobileGlues is not Zink and does not use Turnip. It implements desktop-style OpenGL calls over the device's OpenGL ES 3.x driver, translating desktop GLSL to GLES. Therefore it must be tested as an independent rendering backend; a successful Kopper Zink test does not prove MobileGlues works, and vice versa.

The compatibility JAR is already renderer-agnostic: its current mixins address Voxy's Android native-library and storage assumptions, not a specific GPU or launcher. We should preserve that property. A Minecraft mod cannot install a system graphics driver or manufacture missing GPU features. If MobileGlues does not expose Voxy's required compute, indirect-draw, buffer, and shader functionality, the correct fix belongs in MobileGlues or its configuration—not a fake capability flag in this mod.

MobileGlues support is a first-class test target, but it remains **unverified** until Voxy's actual GL feature checks and draw path pass on-device. Record the exact MobileGlues version, GLES driver, renderer string, GL/GLSL versions, extension set, shader compile results, and visible LOD output.

## Evidence currently available

- The target device can run at least one Vulkan-based Minecraft mod, but that does not prove it exposes every Vulkan feature Zink needs.
- The Voxy log reports that the Mali-G57 path is missing Vulkan features fillModeNonSolid and shaderClipDistance, alongside a Voxy unsupported verdict.
- The log also contains a libc.so.6 load failure. Android uses Bionic rather than glibc; this is a separate native-compatibility issue and must not be confused with Vulkan capability detection.
- Voxy 0.2.18-beta's actual startup gate was verified from its bytecode: `glDispatchComputeIndirect != 0`, `glMultiDrawElementsIndirectCountARB != 0`, and `!hasBrokenDepthSampler`. The AMD/Radeon depth-sampler test does not run on the Mali/Mesa vendor path. The six extensions in the existing GL probe are broader diagnostics, not six explicit startup checks.
- The current docs/glprobe-schema.md describes an OpenGL capability probe. It does not yet provide a complete Vulkan physical-device feature report for Mali.
- The current turnip-plugin and its launcher integration are Adreno/Freedreno-specific.

These observations are preliminary until reproduced with a clean, labelled test run on the target phone.

## Phase 0 — collect decisive evidence

A follow-up launcher patch now adds `vulkanFeatures.fillModeNonSolid` and `vulkanFeatures.shaderClipDistance` to the GL probe report. See [mali-vulkan-probe.md](mali-vulkan-probe.md) and [zalith-launcher-vulkan-features.diff](../patches/zalith-launcher-vulkan-features.diff). The patch is reviewable but has not yet been compiled or run.

1. Record the exact Android system Vulkan device name, vendor ID, device ID, API version and driver version.
2. Query the Vulkan core feature bits required by the Zink version in this repository, especially fillModeNonSolid and shaderClipDistance.
3. Record whether Zalith can select the system Vulkan driver while keeping the existing Kopper Zink renderer.
4. If Zink creates a context, capture the un-overridden OpenGL version, GLSL version, required extensions, shader compilation results and the Voxy draw-test result.
5. Keep the existing Adreno/Turnip setup untouched; perform experiments in separate Minecraft instances and save each run's logs.
6. Repeat the same GL probe and Voxy tests with MobileGlues selected, without assuming that its emulated GL version implies every required feature is implemented.

### Decision gate

- If the system Vulkan driver exposes the features Zink requires, proceed to a system-driver plugin/configuration path and then test Voxy's OpenGL requirements.
- If a required Vulkan feature is genuinely absent, do not hide the warning or spoof the feature bit. Investigate whether the specific Zink feature can be avoided safely; otherwise document that driver/GPU limitation.
- If Zink starts but Voxy's OpenGL requirements fail, identify the exact missing GL extension or shader before changing Mesa.
- Treat the libc.so.6 error separately and retain the existing Android compatibility mixin unless evidence shows it needs a change.

## Phase 1 — minimal implementation (not started)

Only after Phase 0 proves the path is viable:

- Add a Mali/system-Vulkan selection path without loading libvulkan_freedreno.so.
- Make the diagnostic probe report the selected Vulkan source and physical-device feature bits.
- Keep Adreno/Turnip as a separate supported configuration.
- Keep the Fabric compatibility JAR independent of whether the renderer is Kopper Zink or MobileGlues; add renderer-specific mixins only if a reproducible Voxy-side incompatibility is found.
- Add a device result to docs/devices.md only after an on-device test, including whether the test is offscreen or actually presents to the display.

## Acceptance criteria

Mali-G57 support is not considered working until all of these are true on the target phone:

- Zalith selects the intended system Vulkan driver (not Turnip).
- Kopper Zink creates a real desktop OpenGL context without lying through version overrides.
- Voxy's two startup function pointers (`glDispatchComputeIndirect` and `glMultiDrawElementsIndirectCountARB`) are non-zero, and its conditional depth-sampler check passes.
- Voxy's required shaders compile and its compute/indirect draw test passes.
- A Minecraft world loads and Voxy LODs visibly render.
- A separate presentation test confirms the display output is correct.
- The original Adreno path remains buildable and unchanged.
- MobileGlues independently passes the same feature, shader, draw, world-load, and presentation checks; otherwise it must be marked unsupported or partially supported with the exact missing capability.

## Current conclusion

**Do not change GPU checks yet.** The next useful work is honest capability discovery on both renderer paths, not a whitelist edit or a Turnip rebuild. No capability may be spoofed to force Voxy past its checks.