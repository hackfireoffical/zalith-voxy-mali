# Building from source

Every component, and the traps that cost time the first time round.

## Prerequisites

| | |
|---|---|
| Android SDK | with build-tools and platform 35 (`$HOME/Android/Sdk` assumed throughout) |
| Android NDK | for the Mesa builds |
| **JDK 21 and JDK 25** | both, see below |
| meson, ninja | Mesa builds |
| patchelf | required for the RocksDB plugin |

### Two JDKs, on purpose

- **JDK 25** builds `voxy-android-compat`. Voxy ships class file version 69, which a JDK 21
  compiler refuses to even read off the classpath.
- **JDK 21** builds the APKs. The Android Gradle Plugin does not run on 25.

Neither needs root. If your distribution has no JDK packages, or you would rather not install
system-wide, unpack Temurin anywhere and select it per build with `JAVA_HOME`:

```sh
mkdir -p ~/.jdks && cd ~/.jdks
curl -sL https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse | tar xz
curl -sL https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse | tar xz
```

Then prefix the build commands below:

```sh
JAVA_HOME=~/.jdks/jdk-21.0.12+8 ANDROID_HOME=$HOME/Android/Sdk ./gradlew assembleDebug   # APKs
JAVA_HOME=~/.jdks/jdk-25.0.4+7  ./gradlew build                                          # the mod
```

No committed file hardcodes a JDK path. If you prefer, put `org.gradle.java.home=...` in a
`local.properties` (gitignored) instead of setting `JAVA_HOME` each time.

---

## voxy-android-compat (the Fabric mod)

**You must supply a Voxy jar.** Voxy is All-Rights-Reserved, so no copy is vendored here. Drop the
release into `prebuilt/` (gitignored) or pass its path explicitly:

```sh
cd voxy-android-compat
./gradlew build                              # picks up prebuilt/voxy-*.jar
./gradlew build -PvoxyJar=/path/to/voxy.jar  # or point at it directly
# -> build/libs/voxy-android-compat-0.2.0.jar
```

It is a `compileOnly` dependency: needed to compile against Voxy's classes, never shipped.

No fabric-loom, no Minecraft download, no mappings — every mixin target is a Voxy or LWJGL class.
Dependencies are `compileOnly` (Mixin, LWJGL, Gson, and Voxy itself from `prebuilt/`); the game
supplies all of them at runtime.

Output targets release 21 bytecode so the mixin config can stay at `compatibilityLevel: JAVA_21`,
while the *compiler* is 25.

---

## The plugin APKs

All three are `hasCode="false"` packages whose only job is to place native libraries somewhere
Android will execute them from.

```sh
cd <plugin-dir>
ANDROID_HOME=$HOME/Android/Sdk ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### rocksdb-native-plugin

The libraries are prebuilt from
[`io.maryk.rocksdb:rocksdb-android`](https://github.com/marykdb/rocksdb-android) — no need to
cross-compile RocksDB. To re-import a newer version:

```sh
curl -sLO https://repo1.maven.org/maven2/io/maryk/rocksdb/rocksdb-android/10.4.2/rocksdb-android-10.4.2.aar
unzip -j rocksdb-android-10.4.2.aar 'jni/arm64-v8a/*' -d app/src/main/jniLibs/arm64-v8a/
cd app/src/main/jniLibs/arm64-v8a && for f in *.so; do patchelf --set-rpath '$ORIGIN' "$f"; done
```

⚠️ **The patchelf step is load-bearing and easy to forget.** `librocksdbjni.so` ships with no
RUNPATH and needs six sibling libraries. The launcher puts native-plugin directories on the JVM's
library path but **not** into `LD_LIBRARY_PATH`, so the linker finds the JNI library and then fails
to resolve libraries sitting right next to it.

Version note: Voxy bundles `rocksdbjni` 10.2.1 and these natives are 10.4.2. Verified compatible
for every method Voxy calls; see [findings.md](findings.md) §11.

### Building an APK without Gradle

If you have no JDK at all, these packages can be assembled with SDK build-tools alone, since they
contain no code:

```sh
aapt2 link -o skeleton.apk -I $HOME/Android/Sdk/platforms/android-35/android.jar \
    --manifest AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 35 \
    --version-code <n> --version-name "<name>"
# copy lib/ in, then:
zip -r unsigned.apk . -x resources.arsc && zip -X -0 unsigned.apk resources.arsc
zipalign -p -f 4 unsigned.apk aligned.apk
apksigner sign --ks ~/.android/debug.keystore --ks-pass pass:android \
    --ks-key-alias androiddebugkey --key-pass pass:android --out final.apk aligned.apk
```

Three traps: `resources.arsc` **must** be stored uncompressed (`zip -0`) or install fails with
`-124`; `versionCode` must not go backwards; and the manifest needs a `package=` attribute that
Gradle would otherwise inject from `namespace`.

Also — XML comments cannot contain `--`, which will silently break a manifest containing something
like `--set-rpath`.

---

## Turnip (the Vulkan driver)

Built from **upstream** Mesa; only the Vulkan side is needed.

The meson cross-file is [`patches/cross-android-aarch64.ini`](../patches/cross-android-aarch64.ini);
substitute your NDK path into it first.

```sh
git clone --depth 1 --branch mesa-26.1.6 https://gitlab.freedesktop.org/mesa/mesa.git
cd mesa
git apply ../patches/mesa-26.1.6-gralloc-force-linear.diff
NDK=$HOME/Android/Sdk/ndk/<version>/toolchains/llvm/prebuilt/linux-x86_64
sed "s|@NDK@|$NDK|" ../patches/cross-android-aarch64.ini > cross-android-aarch64.ini

meson setup build-android --cross-file cross-android-aarch64.ini \
  -Dplatforms=android -Dplatform-sdk-version=30 -Dandroid-stub=true \
  -Dgallium-drivers= -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl \
  -Dbuildtype=release -Dstrip=true -Db_lto=false -Dcpp_rtti=false \
  -Dopengl=false -Dglx=disabled -Degl=disabled -Dgbm=disabled \
  -Dvalgrind=disabled -Dlibunwind=disabled -Dperfetto=false -Dtools=

ninja -C build-android src/freedreno/vulkan/libvulkan_freedreno.so
```

`kgsl` is the right kernel driver for stock Android; `msm` is for mainline-kernel Linux and will not
work. Build only the driver target — a plain `ninja` also builds a libxml2 test binary that fails
to link for Android, harmlessly but confusingly.

Copy the result into `turnip-plugin/app/src/main/jniLibs/arm64-v8a/`.

More detail, including how the driver plugin is packaged: [turnip-build.md](turnip-build.md).

---

## Kopper Zink (the GL renderer)

Built from the **AngelAuraMC / Swung0x48 fork**, branch `25.0-kopper-android` — *not* upstream Mesa.
[architecture.md](architecture.md) explains why upstream cannot work.

Same cross-file, but the fork additionally needs the `pkgconfig` line pointing at an Android
libdrm build — Mesa 25 has no libdrm wrap fallback, so configuration fails without it. Uncomment
it and substitute both paths.

```sh
cd aamc-prebuilt/swung-mesa
git apply ../../patches/mesa-fork-25.0-my-patches.diff
export PATH=<repo>/tools/bin:$PATH        # glslangValidator
NDK=$HOME/Android/Sdk/ndk/<version>/toolchains/llvm/prebuilt/linux-x86_64
sed -e "s|@NDK@|$NDK|" -e "s|@LIBDRM@|<repo>/libdrm-android|" -e 's|^# pkgconfig|pkgconfig|' \
    ../../patches/cross-android-aarch64.ini > cross-android-aarch64.ini

meson setup build-android --cross-file cross-android-aarch64.ini \
  -Dplatforms=android -Dplatform-sdk-version=30 -Dandroid-stub=true \
  -Dxlib-lease=disabled -Degl=enabled -Dgbm=disabled -Dglx=disabled \
  -Dllvm=disabled -Dopengl=true -Dvulkan-drivers= -Dgallium-drivers=zink \
  -Dzstd=disabled -Dglvnd=false -Degl-lib-suffix=_mesa \
  -Dbuildtype=release -Dstrip=true -Db_lto=false -Dcpp_link_args="-static-libstdc++"

ninja -C build-android src/egl/libEGL_mesa.so src/gallium/targets/dri/libgallium_dri.so
```

Then copy both into `kopper-zink26-plugin/app/src/main/jniLibs/arm64-v8a/` and
`patchelf --set-rpath '$ORIGIN'` each.

### Packaging rules, all load-bearing

- `-Degl-lib-suffix=_mesa` produces `libEGL_mesa.so`. Do not rename it by hand — the soname matters,
  and `libEGL.so` collides with Android's system EGL.
- `RUNPATH=$ORIGIN` so `libEGL_mesa.so` finds `libgallium_dri.so` beside it.
- It must be a **v1** renderer plugin. Only a *selected* v1 plugin's `nativeLibraryDir` is added to
  the library path; v2 plugins cannot host libraries at all.
- v1 plugins bypass the launcher's Mesa environment block, so the plugin manifest must declare the
  whole environment itself.
- The EGL name needs a **leading `/`** in the `renderer` meta-data (`:...:/libEGL_mesa.so`), which
  is expanded against the plugin directory. A bare name resolves to the launcher's own copy.
- Ship a `libhardware.so` stub returning **-1** (`patches/hardware_stub.c`). Mesa's own stub returns
  *success* with an unset module pointer, which sends `u_gralloc_qcom_create` off a bogus pointer;
  -1 falls through to the fallback cleanly. Also ship `libcutils.so`.

---

### A note on the working trees

If you are looking at the author's own checkouts rather than fresh clones: `mesa/` also carries
edits to `src/egl/main/eglcurrent.h` and `src/gallium/drivers/zink/zink_screen.c`, left over from
an abandoned attempt to port the Kopper Android patches to upstream Mesa 26 (see
[`findings.md`](findings.md) §5). They are **not** part of any shipped build — the Turnip build
compiles neither file — and they are deliberately not in `patches/`. A fresh Mesa clone plus
`mesa-26.1.6-gralloc-force-linear.diff` reproduces the shipped driver.

## The launcher (optional)

Only needed for the GL capability probe, which is development tooling and not required to play.

```sh
cd ZalithLauncher2
git apply ../patches/zalith-launcher-glprobe.diff
keytool -genkeypair -keystore /tmp/debug.jks -alias movtery_zalith_debug \
        -storepass localdebug -keypass localdebug -keyalg RSA -validity 3650 -dname CN=debug
./gradlew assembleDebug -Pdebug_keystore_path=/tmp/debug.jks
```

The launcher's real debug keystore password is a secret in its repository, hence the throwaway.
None is committed here.

⚠️ **Build-base warning (2026-12-18):** source-history inspection found that the patch's
`Android.mk` base blob (`4e4e356`) matches upstream commit
[`3f6bb8c35b4ca9be447b06e36522c228a11f2783](https://github.com/ZalithLauncher/ZalithLauncher2/commit/3f6bb8c35b4ca9be447b06e36522c228a11f2783)
from 2026-05-13. However, the patch's `build.gradle.kts` base blob (`99b3dd7`) does **not**
match that commit's file blob (`2af5897`). The two existing-file hunks therefore appear to come
from different source states, or one hunk was authored against another branch/revision. The
current upstream `main` also has different blobs for both files. The added probe source files
are new files introduced by the patch.

This narrows the provenance but does not yet identify one clean base commit. Do not treat the
patch as validated and do not build a diagnostic APK yet. Next we need to locate the exact
`build.gradle.kts` blob/revision (or rebase that small keystore/runner change onto a pinned
current commit), then validate the full patch with `git apply --check`.

⚠️ `patches/zalith-launcher-glprobe.diff` modifies GPL-3.0 code and is itself GPL-3.0-or-later,
unlike the rest of this repository. Anything built from it inherits those terms.
