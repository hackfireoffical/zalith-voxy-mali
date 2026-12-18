# Mali Vulkan feature probe

Status: **diagnostic patch; not yet applied to a built Zalith APK.**

## Why this patch exists

The existing GL probe records the Vulkan physical-device identity, then reports only the desktop-GL capabilities exposed by Zink. It does not record the two Vulkan 1.0 core feature bits named in the Redmi Note 12S log: `fillModeNonSolid` and `shaderClipDistance`.

This follow-up patch adds a `vulkanFeatures` JSON object to the native GL probe and advances the report schema from v3 to v4 on both the C and Kotlin sides. It queries the selected Vulkan physical device using `vkGetPhysicalDeviceFeatures` and reports the driver's actual values. The Kotlin model and parser tests now consume both fields. It does not override, enable, or spoof either feature.

## Apply order

1. Apply `patches/zalith-launcher-glprobe.diff` to the matching Zalith Launcher source revision.
2. Apply `patches/zalith-launcher-vulkan-features.diff` on top of it.
3. Build the launcher GL probe and run it on the Redmi Note 12S.
4. Save the complete JSON report and the logcat lines tagged `GLProbeNative`.

These patches target the exact native file path created by the first patch: `ZalithLauncher/src/main/jni/glprobe/gl_probe.c`. They are not standalone against an unmodified Zalith checkout.

## New JSON fields

```json
"vulkanFeatures": {
  "fillModeNonSolid": false,
  "shaderClipDistance": false
}
```

Both values are booleans from `VkPhysicalDeviceFeatures` for the first enumerated physical device. When no usable device exists, both are reported as `false`; inspect `vulkanDevice.usable` and `vulkanDevice.failure` before interpreting them. The report schema version is now `4`.

## Interpretation

- `false` means the selected Vulkan driver reports that feature unavailable. Do not patch the report or pretend the feature exists.
- `true` means the Vulkan driver advertises the feature; it does not prove Zink is using that same driver or that the full Voxy GL feature set works.
- `vulkan.source` must be `system` for this first Mali investigation. A `turnip` result is not a valid Mali path.
- The existing probe creates an offscreen GL context. Even a passing Voxy draw test does not prove Kopper presentation to the Android display works.

## Current limitation

This is a narrow first diagnostic step. It does not query Vulkan extension features, memory heaps, queue-family support, or Android hardware-buffer external-memory support. Those may be needed later if the core feature bits pass but Zink still fails.

## Build validation

The patch-application check is being run against current upstream `main` through GitHub Actions. This validates patch structure/application only; it does **not** compile the Android native code or run it on the Redmi Note 12S. Treat it as a diagnostic source patch, not a tested APK.