# MobileGlues compatibility investigation

Status: **not yet tested with Voxy on the target device**.

Target: Redmi Note 12S (MediaTek Helio G96, Mali-G57 MC2), Android 15, Zalith Launcher 2, Minecraft 26.1.2, Fabric, Voxy 0.2.18-beta.

## Why this is a separate path

[MobileGlues](https://github.com/MobileGL-Dev/MobileGlues-release) implements desktop-style OpenGL calls over the host OpenGL ES 3.x implementation. It translates desktop GLSL to GLES and is designed for Minecraft Java Edition. It is not Mesa Zink, does not use Turnip, and must not be configured as though it were a Vulkan driver.

Voxy's rendering path needs a specific set of modern desktop-GL features, including compute shaders, shader draw parameters, indirect drawing, buffer storage, direct state access, and image load/store. MobileGlues may implement some or all of these through emulation, but its advertised GL version alone is not proof that the exact Voxy shader and draw path works.

## What the compatibility mod can do

The existing `voxy-android-compat` Fabric JAR fixes Android-specific assumptions in Voxy:
- handles the glibc `libc.so.6` load failure on Android/Bionic;
- selects an Android-compatible storage default for new worlds.

Those fixes are independent of the renderer. The same JAR should be usable with Kopper Zink and MobileGlues unless testing reveals a renderer-specific Voxy-side issue.

The JAR cannot add missing GLES driver functionality, install a graphics driver, or safely fake unsupported GL extensions. If a required feature is absent from MobileGlues, that needs a MobileGlues-side implementation or an explicitly supported alternative Voxy rendering path.

## Test matrix

| Check | Kopper Zink + system Vulkan | MobileGlues |
|---|---|---|
| Renderer actually selected | not yet verified on Mali | not yet verified |
| GL / GLSL version | pending device probe | pending device probe |
| Six Voxy-required extensions | pending device probe | pending device probe |
| Required function entry points | pending | pending |
| Voxy vertex and compute shaders compile | pending | pending |
| Compute-generated indirect draw test | pending | pending |
| World loads and LODs visibly render | pending | pending |
| Display presentation is correct | pending | pending |

## Test procedure

1. Use separate Minecraft instances so renderer changes cannot contaminate the comparison.
2. Keep Minecraft, Fabric, Sodium, Voxy, and the compatibility JAR versions identical between runs.
3. Run the GL capability probe once with Kopper Zink + the Android system Vulkan driver.
4. Run the same probe with MobileGlues selected. Record its exact version and GLES driver.
5. For each run, capture the real GL renderer/version strings, required extensions and function pointers, shader compilation results, and the Voxy draw-test result.
6. Only after the probe passes, enter a world with vanilla render distance set low and verify that Voxy LODs visibly extend beyond it.
7. Record presentation separately; an off-screen test is not proof that the phone display is rendering correctly.

## Acceptance rule

MobileGlues is supported only after the complete Voxy feature and draw path passes on the target phone and LODs are visibly rendered in a real world. Until then, status is **unverified**, not supported or unsupported.

## Existing upstream compatibility evidence

The MobileGlues project's public mod-support data includes a report marking **Voxy 0.2.18 as incompatible** in one tested configuration (the report also notes that its Minecraft version was 26.2, so it is not an exact match for this project's 26.1.2 target). This is a real warning, not proof that every MobileGlues/device combination fails. It means we should reproduce the failure and identify the first failing Voxy operation before attempting a fix. See the [MobileGlues mod support matrix](https://github.com/MobileGL-Dev/MobileGlues-release/blob/main/ModSupportMatrix.md) and its [device report](https://github.com/MobileGL-Dev/MobileGlues-release/blob/main/DeviceReports/peridot-2.md).

MobileGlues 2.0.1 also documents improvements to indirect multi-draw overhead and conditional clip/cull-distance support. Those are relevant capabilities, but do not by themselves establish that Voxy's full shader and draw pipeline is supported.
