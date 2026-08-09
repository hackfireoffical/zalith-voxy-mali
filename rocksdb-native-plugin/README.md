# rocksdb-native-plugin

A Zalith Launcher 2 native-library plugin APK that ships RocksDB's Android arm64 natives, so
Voxy's own RocksDB storage backend works and LODs persist instead of piling up in RAM.

Full context: [../docs/findings.md](../docs/findings.md) §4.8 and §10.

## Why an APK and not a mod resource

Android will not `dlopen` a library out of an app's writable data directory, so a `.so` shipped
inside a mod jar and unpacked at runtime cannot be loaded. Native libraries have to arrive in an
APK and be executed from its `nativeLibraryDir`. That is why the launcher has a native-plugin API
at all, and why the `zstd_dhcompat` plugin exists for Distant Horizons.

## Why nothing needs patching

`org.rocksdb.NativeLibraryLoader.loadLibrary()` tries, in order:

1. `System.loadLibrary("rocksdbjni")` — resolved against `java.library.path`
2. `System.loadLibrary("rocksdbjni-linux-aarch64")`
3. extract from the jar — this is the step that fails on Android with
   `RuntimeException: null was not found inside JAR`, because `Environment.getJniLibraryFileName()`
   has no name for this platform

`NativePluginManager.getPaths()` puts this APK's `nativeLibraryDir` on the JVM's library path
(`Launcher.getRuntimeLibraryPath()`), so step 1 succeeds. Voxy and `rocksdbjni` are untouched.

## Contents

Prebuilt from [marykdb/rocksdb-android](https://github.com/marykdb/rocksdb-android)
(`io.maryk.rocksdb:rocksdb-android:10.4.2`), arm64-v8a only:

```
librocksdbjni.so  librocksdb.so  libzstd.so  libsnappy.so  liblz4.so  libbz2.so  libc++_shared.so
```

### The `$ORIGIN` rule

`librocksdbjni.so` ships with **no RUNPATH** and `NEEDED` entries for the six siblings above. The
launcher adds native-plugin directories to the JVM's library path but **not** to the
`LD_LIBRARY_PATH` environment variable (`getRuntimeLibraryPath()` includes them,
`getLibraryPath()` does not), so the dynamic linker would find `librocksdbjni.so` and then fail to
resolve libraries sitting right beside it. Every shipped `.so` therefore has
`RUNPATH=$ORIGIN` applied with `patchelf`. Same rule as the Mesa renderer plugin (findings.md §5).

If you re-import the libraries from a new AAR, **re-apply patchelf** — this is the step that will
silently break.

## Version skew, and why it is probably fine

Voxy bundles `rocksdbjni` **10.2.1**; these natives are **10.4.2**, the nearest published build.
The Java side declares 1522 native methods and this `.so` exports all but a handful, none of which
Voxy calls — its usage is 37 mainstream entry points (`open`/`get`/`put`/`delete`/`newIterator`/
`flushWal` plus options). The residual risk is a changed *signature* on a non-overloaded method,
which a symbol-name check cannot see; it would fail loudly on first call rather than corrupt data.

## Building

```sh
ANDROID_HOME=$HOME/Android/Sdk ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Needs **JDK 21** (`JAVA_HOME=/path/to/jdk21 ./gradlew ...`). AGP does not run on JDK 25, which is
what the compat mod needs — see [../docs/building.md](../docs/building.md).

## Status

✅ **Verified on device** (Adreno 830 / Android 15, 2026-08-09) with compat mod 0.2.0 and unpatched
Voxy 0.2.18:

- no `not found inside JAR` — RocksDB's `System.loadLibrary` path was taken;
- no `dlopen` / `UnsatisfiedLinkError` naming any shipped library — `$ORIGIN` resolved the siblings;
- a fresh world's `voxy/config.json` was written as `"TYPE": "RocksDB"`;
- `voxy/` grew to **5.3 GB on disk** — sections really are being persisted, which is also the
  proof the native ran, since RocksDB cannot write SST files without it;
- the session survived **8+ minutes**, against 1m00 / 1m53 / 4m30 crashes with the Memory backend.

Redeploy and re-check any time with `../scripts/deploy_rocksdb_test.sh` and `--check`.

Note the `--check` mapping count does **not** work: `/proc/<pid>/maps` of another app is
unreadable without root on a production build. Survival past the old 1–2 minute crash is the
usable proxy.

⚠️ Storage grows fast when `voxyworldgenv2` is installed — roughly **500 MB/min** while it
pre-generates terrain, even standing still. Fine on a device with room to spare; worth watching
otherwise. Whether RocksDB compression is actually enabled here has not been checked.
