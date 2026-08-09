# Turnip Driver Plugin (Mesa 26.1.6)

A driver plugin APK for **Zalith Launcher 2** (FCL-compatible plugin format) shipping a
Mesa **Turnip** Vulkan driver built for arm64 Android with the KGSL kernel-mode driver.

**Why it exists:** the Turnip bundled with Zalith predates Adreno 8xx. On an Adreno 830
(Snapdragon 8 Elite) it loads and then enumerates **zero** Vulkan devices, and the launcher —
which treats "loaded" as "working" — hands that to Zink, which segfaults. Installing this
plugin and selecting it in the driver picker sidesteps that entirely.

Verified on an **AYN Odin 3 / Adreno 830 / Android 15**: Vulkan **1.4.354**, desktop
**OpenGL 4.6 core** through Zink, and every extension Voxy requires — including a passing
end-to-end `glMultiDrawElementsIndirectCount` draw test.

## Install

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then in Zalith: **Settings → Renderer → Vulkan driver → "Turnip (Mesa 26.1.6)"**.

The plugin appears in the app drawer as *Turnip Driver (Mesa 26.1.6)*. Tapping it does
nothing useful — it carries no code, only the driver.

## Who this is for

- **Adreno 8xx (Snapdragon 8 Elite / 8 Gen 4 and newer):** required today; the bundled driver
  cannot drive these GPUs at all.
- **Adreno 6xx/7xx:** probably unnecessary — the bundled Turnip is expected to work. Try
  without the plugin first, and only reach for it if the GL probe reports
  `turnipLoaded: false`. Newer Turnip may still be faster or fix specific bugs.
- **Non-Adreno (Mali, Xclipse, PowerVR):** useless. Turnip is Adreno-only, and the launcher
  gates on an Adreno GL renderer string before even trying to load it.

## How the launcher finds it

`PluginLoader.loadAllPlugins()` runs `queryIntentActivities(Intent(ACTION_MAIN), GET_META_DATA)`
and `DriverPluginManager.parseApkPlugin()` accepts any non-system package whose *application*
meta-data has `fclPlugin=true` plus a `driver` name string. The package's `nativeLibraryDir`
then becomes `DRIVER_PATH`, and the launcher's linker-namespace bypass loads
`libvulkan_freedreno.so` out of it.

Three constraints follow, and all three are load-bearing:

1. There must be an activity with an `ACTION_MAIN` intent-filter, or the package is never
   enumerated.
2. `android:extractNativeLibs` must be `true` — the driver is loaded **by path**, so it has to
   exist as a real file under `/data/app/.../lib/arm64`.
3. The driver must keep the filename `libvulkan_freedreno.so`. The launcher passes `NULL` for
   the driver-library argument, which selects that name by default.

## Rebuilding the driver

The `.so` in `app/src/main/jniLibs/arm64-v8a/` is a prebuilt. To regenerate it (different Mesa
version, different ABI), follow `docs/turnip-build.md` in the launcher repo, then
copy the result over the file here. Sanity-check before shipping:

```sh
llvm-nm -D --defined-only libvulkan_freedreno.so     # exactly one symbol: HMI
llvm-readelf -d libvulkan_freedreno.so | grep NEEDED # must NOT need libc++_shared.so
```

## Licence

The bundled driver is **Mesa**, MIT-licensed — see <https://mesa3d.org>. Built from tag
`mesa-26.1.6` with:

```
-Dplatforms=android -Dplatform-sdk-version=30 -Dandroid-stub=true
-Dgallium-drivers= -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl
-Dbuildtype=release -Dstrip=true -Dcpp_rtti=false
```

Redistribute Mesa's copyright and licence notices along with the binary. The plugin scaffolding
itself is trivial and carries no code.
