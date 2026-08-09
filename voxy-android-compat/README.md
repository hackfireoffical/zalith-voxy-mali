# voxy-android-compat

A small Fabric mod that makes [Voxy](https://modrinth.com/mod/voxy) run on Android under Zalith
Launcher 2. It exists to replace out-of-tree hacks with something that survives a Voxy update.

Full context: [../docs/findings.md](../docs/findings.md).

## What it does

| Mixin | Replaces | Problem |
|---|---|---|
| `ThreadUtilsMixin` | the bytecode-patched Voxy jar (findings.md §4.1) | `ThreadUtils.<clinit>` loads `libc.so.6`, the glibc soname, which does not exist on Bionic. Voxy means to tolerate the failure but catches `Exception` while LWJGL throws `UnsatisfiedLinkError`. The mixin redirects the call and rethrows as an unchecked `Exception`, so **Voxy's own** handler runs |
| `VoxyClientInstanceMixin` | `../scripts/fix_voxy_storage.sh` (findings.md §4.7) | Voxy writes a storage config on first sight of a world, hardcoded to `CompressionAdaptor(ZSTD) → RocksDB`, which has no Android natives — the world load hangs. The mixin swaps only the *default*, so existing configs are untouched |

## Building

```sh
./gradlew build      # -> build/libs/voxy-android-compat-0.2.0.jar
```

Deploy by copying the jar into the instance's `mods/` directory. It requires `voxy` to be present
and does nothing on its own.

### Why there is no fabric-loom here

Every mixin target is a Voxy or LWJGL class, and those names are stable — no Minecraft class is
referenced, so there is nothing to remap and no mappings are needed. That avoids depending on loom
supporting Minecraft 26.1.2, which is newer than the tooling generally tracks. **If a future mixin
needs to touch a Minecraft class, this has to move to loom**, and that is not a small change.

### Toolchain

The compiler must be **JDK 25**: Voxy 0.2.18 ships class file version 69, which a JDK 21 compiler
refuses to read off the classpath. The mod's own bytecode is emitted as release 21 so the mixin
config can stay at `compatibilityLevel: JAVA_21`.

Select it with `JAVA_HOME=/path/to/jdk25 ./gradlew build`; no committed file hardcodes a JDK path.

**Voxy is All-Rights-Reserved**, so no copy is vendored. Put the release in `../prebuilt/` or pass
`-PvoxyJar=/path/to/voxy.jar`. It is `compileOnly` — needed to compile, never shipped.

## Status

Both mixins are **verified on device** (Adreno 830, Android 15) against the **unpatched** Voxy
0.2.18 release:

- the game reaches the main menu, where the unpatched jar previously died during startup, and the
  log shows Voxy's own `ThreadUtils` error handler logging the failure and continuing;
- deleting a world's `voxy/config.json` and rejoining makes Voxy write `"TYPE": "Memory"` where it
  would have written RocksDB, and the world loads with the render system up.

## Versions — which one to run

| | storage default | needs | state |
|---|---|---|---|
| **0.2.0** | `RocksDB` | `../rocksdb-native-plugin/` installed | ✅ **verified on device; use this one** |
| **0.1.0** | `Memory` | nothing | fallback only — starts reliably, **crashes after 1–2 min** |

0.1.0's `Memory` default never evicts: every ingested section is retained in its own ~64 KiB
native allocation, just past the largest size class Android's scudo serves from its primary
allocator, so each becomes an individual `mmap`. At roughly 29k live sections the process exceeds
`vm.max_map_count` (65530) and the next allocation anywhere in the JVM fails — with RAM still free.
A hard crash immune to heap tuning. So 0.1.0 fixes *starting*, not *staying up*.

0.2.0 switches the default to plain `RocksDB` (no compression adaptor — RocksDB compresses
internally with its own zstd). **It requires the native plugin**; without it RocksDB has no library
and world load fails loudly, which is preferred over silently reverting to a backend that crashes
later. Keep the 0.1.0 jar as the fallback until 0.2.0 is confirmed.
