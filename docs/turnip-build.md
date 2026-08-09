# Building Turnip for Adreno 8xx

The Turnip bundled with Zalith (`jniLibs/arm64-v8a/libvulkan_freedreno.so`, Mesa 23.x era)
**loads but exposes no device on Adreno 830** — see `devices.md`. Adreno 8xx support landed in
Mesa well after that build. This is how to produce a working driver.

Verified working: **Mesa 26.1.6** on an AYN Odin 3 (Snapdragon 8 Elite / Adreno 830), giving
Vulkan **1.4.354** where the bundled driver gave nothing.

## Prerequisites

- Android NDK (used here: **30.0.14904198**, clang 21). The NDK that Gradle pins (25.2.9519653)
  also works for the launcher itself; the driver build is independent of it.
- `meson` ≥ 1.1, `ninja`, `python3` with `mako` and `pyyaml` (`pip install --user meson mako pyyaml`).
- `glslangValidator` on `PATH`. Prebuilt:
  `https://github.com/KhronosGroup/glslang/releases/download/16.5.0/glslang-16.5.0-linux-x86_64-release.tar.gz`

## Cross file

`cross-android-aarch64.ini` — adjust the NDK path and API level to taste:

```ini
[binaries]
ar     = '<NDK>/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-ar'
c      = ['<NDK>/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android30-clang']
cpp    = ['<NDK>/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android30-clang++']
c_ld   = 'lld'
cpp_ld = 'lld'
strip  = '<NDK>/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip'
llvm-config = '/dev/null'

[host_machine]
system     = 'android'
cpu_family = 'aarch64'
cpu        = 'armv8'
endian     = 'little'

[built-in options]
# Do NOT add -fvisibility=hidden here. It also applies to the android_stub
# libraries, which then export nothing, and the driver fails to link with a
# confusing pile of "undefined symbol: hw_get_module" errors.
# Turnip controls its own exports via src/vulkan/vulkan-android.sym.
c_args        = ['-O2']
cpp_args      = ['-O2']
# Match the bundled driver's dependency set; without this the result also needs
# libc++_shared.so, which the linker-namespace bypass will not resolve.
cpp_link_args = ['-static-libstdc++']
```

## Build

```sh
git clone --depth 1 --branch mesa-26.1.6 https://gitlab.freedesktop.org/mesa/mesa.git
cd mesa

meson setup build-android \
  --cross-file cross-android-aarch64.ini \
  -Dplatforms=android -Dplatform-sdk-version=30 -Dandroid-stub=true \
  -Dgallium-drivers= -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl \
  -Dbuildtype=release -Dstrip=true -Db_lto=false -Dcpp_rtti=false \
  -Dopengl=false -Dglx=disabled -Degl=disabled -Dgbm=disabled \
  -Dvalgrind=disabled -Dlibunwind=disabled -Dperfetto=false -Dtools=

# Build ONLY the driver target. A plain `ninja` also builds a libxml2 test
# binary that fails to link for Android; it is unrelated and harmless.
ninja -C build-android src/freedreno/vulkan/libvulkan_freedreno.so
```

`kgsl` is the right KMD for stock Android (Qualcomm's kernel driver); `msm` is for
mainline-kernel Linux and will not work here.

## Sanity-check the result before shipping it

It must match the bundled driver's shape exactly:

```sh
llvm-nm -D --defined-only libvulkan_freedreno.so     # -> exactly one symbol: HMI
llvm-readelf -d libvulkan_freedreno.so | grep NEEDED # -> no libc++_shared.so
strings libvulkan_freedreno.so | grep "Adreno (TM) 830"
```

`HMI` is the Android HAL module symbol; the Android Vulkan loader finds the driver through
it, not through `vk_icdGetInstanceProcAddr`. A driver exporting the ICD entry points instead
was built for desktop and will not load here.

## Deploying it

**For testing** (what was done to close M1): drop the `.so` into
`ZalithLauncher/src/main/jniLibs/arm64-v8a/` under a distinct name, e.g.
`libvulkan_freedreno_v26.so`, rebuild, and pass `driverLibName` to the probe:

```kotlin
GLProbe.probe(
    driverDir = nativeDir,
    nativeDir = nativeDir,
    cacheDir  = cacheDir.absolutePath,
    driverLibName = "libvulkan_freedreno_v26.so",
)
```

Both drivers can sit side by side, which makes A/B comparison trivial — see
`GLProbeDeviceTest`.

**For users**, the supported route is a **driver plugin APK** — built and verified; see the
`turnip-plugin/` project. `DriverPluginManager` consumes any non-system package whose
*application* meta-data carries `fclPlugin=true` and a `driver` name, shipping
`libvulkan_freedreno.so` in its `jniLibs/arm64-v8a/`; the plugin's `nativeLibraryDir` becomes
`DRIVER_PATH`. This matters because Android blocks executing code from an app's writable data
directory, so a driver cannot simply be downloaded into place — it has to arrive inside an
installed APK.

Three requirements are load-bearing:

1. an activity with an `ACTION_MAIN` intent-filter, or `PluginLoader`'s
   `queryIntentActivities(Intent(ACTION_MAIN), …)` never sees the package;
2. `android:extractNativeLibs="true"`, because the driver is loaded **by path**;
3. the filename must stay `libvulkan_freedreno.so` — the launcher passes `NULL` for the
   driver-library argument, which selects that default name.

Verified end to end on the Odin 3: the launcher's own `PluginLoader` discovered the plugin,
and probing through the path it reported gave `source: turnip`, Vulkan 1.4.354, GL 4.6 core
and `supported: true`. **No launcher code changes are needed** — a user installs the APK and
picks the driver in Settings.

## Licensing

Mesa is MIT-licensed; redistributing a built Turnip is fine provided the licence and
copyright notices travel with it. If a driver plugin APK is published, include Mesa's
licence text and state the exact Mesa tag and build options used.
