# Mali port investigation

Status: **Phase 0 — capability discovery. No Mali support is implemented yet.**

Target device: Redmi Note 12S, MediaTek Helio G96, Mali-G57 MC2, Android 15, Zalith Launcher 2, Kopper Zink.

## Important architecture correction

Voxy does not inherently require an Adreno GPU. Its hard gate is a set of desktop OpenGL capabilities, including compute shaders and indirect drawing. The existing Android stack in this repository is Adreno-only because it supplies Mesa Turnip, which is Mesa's Freedreno Vulkan driver for Qualcomm Adreno GPUs.

We should **not** try to make Turnip drive Mali. The first experiment should determine whether the existing Kopper Zink build can use the Mali device's Android system Vulkan driver. Zink translates OpenGL to Vulkan; it is not itself an Adreno-only renderer.

The original Adreno path must remain intact. Mali support should be an additional path, not a replacement.

## Evidence currently available

- The target device can run at least one Vulkan-based Minecraft mod, but that does not prove it exposes every Vulkan feature Zink needs.
- The Voxy log reports that the Mali-G57 path is missing Vulkan features fillModeNonSolid and shaderClipDistance, alongside a Voxy unsupported verdict.
- The log also contains a libc.so.6 load failure. Android uses Bionic rather than glibc; this is a separate native-compatibility issue and must not be confused with Vulkan capability detection.
- The current docs/glprobe-schema.md describes an OpenGL capability probe. It does not yet provide a complete Vulkan physical-device feature report for Mali.
- The current turnip-plugin and its launcher integration are Adreno/Freedreno-specific.

These observations are preliminary until reproduced with a clean, labelled test run on the target phone.

## Phase 0 — collect decisive evidence

A follow-up launcher patch now adds `vulkanFeatures.fillModeNonSolid` and `vulkanFeatures.shaderClipDistance` to the GL probe report. See [mali-vulkan-probe.md](mali-vulkan-probe.md) and [zalith-launcher-vulkan-features.diff](../patches/zalith-launcher-vulkan-features.diff). The patch is reviewable but has not yet been compiled or run.

1. Record the exact Android system Vulkan device name, vendor ID, device ID, API version and driver version.
2. Query the Vulkan core feature bits required by the Zink version in this repository, especially fillModeNonSolid and shaderClipDistance.
3. Record whether Zalith can select the system Vulkan driver while keeping the existing Kopper Zink renderer.
4. If Zink creates a context, capture the un-overridden OpenGL version, GLSL version, required extensions, shader compilation results and the Voxy draw-test result.
5. Keep the existing Adreno/Turnip setup untouched; perform experiments in a separate Minecraft instance and save each run's logs.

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
- Add a device result to docs/devices.md only after an on-device test, including whether the test is offscreen or actually presents to the display.

## Acceptance criteria

Mali-G57 support is not considered working until all of these are true on the target phone:

- Zalith selects the intended system Vulkan driver (not Turnip).
- Kopper Zink creates a real desktop OpenGL context without lying through version overrides.
- All six Voxy-required GL extensions are advertised.
- Voxy's required shaders compile and its compute/indirect draw test passes.
- A Minecraft world loads and Voxy LODs visibly render.
- A separate presentation test confirms the display output is correct.
- The original Adreno path remains buildable and unchanged.

## Current conclusion

**Do not change GPU checks yet.** The next useful code change is a diagnostic Vulkan-feature report, not a whitelist edit or a Turnip rebuild.