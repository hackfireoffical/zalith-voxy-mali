# Voxy on Android

Run [Voxy](https://modrinth.com/mod/voxy) — a level-of-detail renderer that draws terrain far beyond
Minecraft's own render distance — on an Android phone or handheld, under
[Zalith Launcher 2](https://github.com/ZalithLauncher/ZalithLauncher2).

Voxy needs **desktop OpenGL 4.6**, which Android does not have. This project supplies it: a Mesa
stack (Kopper Zink on Turnip) packaged as launcher plugins, plus a small compatibility mod and a
native library plugin that fix the places where Voxy assumes it is running on a desktop.

|  |  |
|---|---|
| **Status** | Working. LODs render, persist across sessions, and survive long play sessions. Shaders work with Voxy-aware shaderpacks. |
| **Verified on** | AYN Odin 3 — Snapdragon 8 Elite (SM8750), **Adreno 830**, Android 15 |
| **Game** | Minecraft 26.1.2 + Fabric Loader 0.19.2 |
| **Not measured** | frame rate. Everything here is verified correct, nothing is verified fast — see [docs/open-points.md](docs/open-points.md) |

<p align="center">
  <img src="docs/images/voxy-lod-with-shaders.png" width="49%" alt="Voxy LODs with a shaderpack">
  <img src="docs/images/rocksdb-persistent-lod.png" width="49%" alt="Voxy LOD vista">
</p>

---

## Will this work on my device?

| Requirement | Why |
|---|---|
| **Adreno 7xx / 8xx GPU** | The graphics stack is Mesa **Turnip**, which is a Qualcomm Adreno driver. Mali and PowerVR are not supported. |
| **arm64** | Every shipped native library is arm64-v8a only. |
| **Android 11+** | Needed for the launcher's plugin mechanism. Verified on 15. |
| **~8 GB free storage** | Voxy's LOD database grows fast. See [Storage](#storage-use). |
| **Zalith Launcher 2** | This relies on its renderer/driver/native plugin APIs. Other PojavLauncher forks are untested. |

Only Adreno 830 has actually been tested. Other Adreno 7xx/8xx parts are likely but unproven, and
the Turnip fix in this project ([findings §4.5](docs/findings.md)) was specific to how *this*
device's gralloc reports buffer layout.

---

## The parts

Five pieces install onto the device. Three are APKs (Android will not load a native library from a
mod jar — it has to come from an installed package), and two are ordinary Minecraft mods.

| Part | Kind | What it does | Required? |
|---|---|---|---|
| [`turnip-plugin/`](turnip-plugin/) | driver APK | Mesa **Turnip**, the open Vulkan driver for Adreno. Patched so it stops presenting a scrambled image on Adreno 8xx. | **yes** |
| [`kopper-zink26-plugin/`](kopper-zink26-plugin/) | renderer APK | **Kopper Zink** — desktop OpenGL 4.6 translated to Vulkan. Carries the environment the whole stack needs. | **yes** |
| [`rocksdb-native-plugin/`](rocksdb-native-plugin/) | native APK | RocksDB's Android arm64 libraries, so Voxy can store LODs on disk instead of in RAM. | **yes** |
| [`voxy-android-compat/`](voxy-android-compat/) | Fabric mod | Two mixins: survives Voxy's missing `libc.so.6`, and makes new worlds default to a storage backend that exists on Android. | **yes** |
| [`zink-env-plugin/`](zink-env-plugin/) | renderer APK | Exposes `TU_DEBUG`/`ZINK_DEBUG` as UI pickers. Debugging aid only. | no |

Plus the ordinary mods you install yourself: **Fabric API**, **Sodium 0.9.1**, **Voxy 0.2.18**, and
optionally **Iris**, **Lithium**, and **Voxy World Gen V2**.

Why each part exists, and what breaks without it, is in [docs/architecture.md](docs/architecture.md).

---

## Install

Prebuilt APKs are not published yet — build them first with
[docs/building.md](docs/building.md), or from each directory:

```sh
# APKs need JDK 21; the mod needs JDK 25 and a user-supplied Voxy jar in prebuilt/
export ANDROID_HOME=$HOME/Android/Sdk
for p in turnip-plugin kopper-zink26-plugin rocksdb-native-plugin; do
  ( cd $p && JAVA_HOME=/path/to/jdk21 ./gradlew assembleDebug )
done
( cd voxy-android-compat && JAVA_HOME=/path/to/jdk25 ./gradlew build )
```

### 0. If you used a pre-release build

Package IDs changed from `com.movtery.zalithlauncher.*` to `in.alexkarl.zalithvoxy.*` before the
first release — the old ones sat in the launcher author's namespace, which was never ours to use.
Android treats the new IDs as different apps, so uninstall the old ones first or you will have both
listed in the plugin picker:

```sh
adb uninstall com.movtery.zalithlauncher.driver.turnip
adb uninstall com.movtery.zalithlauncher.renderer.kopperzink26
adb uninstall com.movtery.zalithlauncher.nativeplugin.rocksdb
adb uninstall com.movtery.zalithlauncher.renderer.zinkenv
```

Then re-select the renderer and driver in step 3 — `version.config` still names the old IDs.

### 1. Install the three plugin APKs

```sh
adb install -r turnip-plugin/app/build/outputs/apk/debug/app-debug.apk
adb install -r kopper-zink26-plugin/app/build/outputs/apk/debug/app-debug.apk
adb install -r rocksdb-native-plugin/app/build/outputs/apk/debug/app-debug.apk
```

They appear in Zalith's launcher plugin list once installed. Nothing else is needed to register
them.

### 2. Set up the Minecraft instance

Create a **26.1.2 + Fabric 0.19.2** instance in the launcher, then put these in its `mods/`:

| Mod | Version | Note |
|---|---|---|
| Fabric API | 0.148.2+26.1.2 | |
| Sodium | **0.9.1+mc26.1.2** | Voxy pins this exactly — do not substitute |
| Voxy | 0.2.18-beta | the **stock** release; no patched jar needed |
| `voxy-android-compat` | 0.2.0 | from `voxy-android-compat/build/libs/` |
| Iris | **1.11.3+mc26.1.2** | optional, for shaders — older Iris will not resolve |
| Lithium, Voxy World Gen V2 | any matching | optional |

### 3. Point the instance at the renderer and driver

In the launcher, for that version: **Renderer** → "Kopper Zink (Mesa 25.0.7 fork)", **Driver** →
"Turnip", **Graphics API** → **OpenGL** (never Vulkan; Voxy is GL-only).

Equivalently, edit `version.config` in the instance directory:

```json
{
  "renderer": "in.alexkarl.zalithvoxy.renderer.kopperzink",
  "driver": "in.alexkarl.zalithvoxy.driver.turnip",
  "graphicsApi": "OPENGL"
}
```

### 4. Check one launcher setting

**Global settings → "Prefer system Vulkan driver" must be OFF.** If it is on, the game runs on
Qualcomm's proprietary Vulkan driver, whose shader compiler segfaults on Voxy's shaders. This
setting is applied independently of the renderer plugin, so it can silently override everything
above.

That's it. Launch the game and enter a world.

---

## Verify it worked

In the game log (`logs/latest.log` in the instance directory):

```
OpenGL Renderer: zink Vulkan 1.4(Adreno (TM) 830 (MESA_TURNIP))
OpenGL Version:  4.6 (Compatibility Profile) Mesa 25.0.7
[VoxyRenderSystem]: Voxy render system created with 536870912 geometry capacity,
                    using pipeline 'NormalRenderPipeline' with renderer 'MDICSectionRenderer'
```

Three things to confirm:

- `MESA_TURNIP` in the renderer string — you are on Turnip, not the proprietary driver.
- `4.6 (Compatibility Profile)` — desktop GL, not ES.
- `Voxy render system created` — Voxy is alive rather than shut down.

**The honest test that LODs are actually drawing** is to set vanilla render distance to **2** (32
blocks). If terrain still reaches the horizon, that geometry can only be Voxy's. A pretty screenshot
at render distance 32 proves nothing.

---

## Shaders

Iris works, with one catch: **Voxy LODs only render if the shaderpack itself supports Voxy.** The
pack must ship `voxy.json`, `voxy_opaque.glsl` and `voxy_translucent.glsl`. Check before blaming
the stack:

```sh
unzip -l YourShaderpack.zip | grep -i voxy
```

Support is recent, so an old copy of a pack that supports it today will still fail silently —
Complementary Reimagined **r5.7.1** has none, **r5.8.1** has them. The game log tells you which
you have:

| pipeline at world load | meaning |
|---|---|
| `NormalRenderPipeline` | no shaders, or a pack without Voxy support — LODs will not draw under shaders |
| `IrisVoxyRenderPipeline` | the pack supplies Voxy programs — LODs draw |

---

## Storage use

Voxy's LOD database grows **fast** — around 500 MB/minute while Voxy World Gen V2 pre-generates
terrain, even standing still, reaching several GB in minutes. This is normal: it is the same data
that used to sit in RAM, now on disk, which is exactly why long sessions no longer crash. Budget
several GB per world, and expect faster growth with the world-gen mod installed.

---

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| Scrambled image, 64×16 pixel blocks | Turnip got no buffer layout from gralloc | Use this project's Turnip build; it sets `FD_GRALLOC_FORCE_LINEAR=1`. [§4.5](docs/findings.md) |
| Black screen, game otherwise responsive | Renders but never presents | The renderer plugin needs the Kopper Android present path — use this project's build. [§5](docs/findings.md) |
| Crash on startup, `UnsatisfiedLinkError: libc.so.6` | Voxy assumes glibc | Install `voxy-android-compat`. [§4.1](docs/findings.md) |
| Stuck loading bar, or stuck "saving world" on a server | Voxy defaulted to RocksDB with no natives | Install `rocksdb-native-plugin` **and** `voxy-android-compat`. [§4.3/§4.7](docs/findings.md) |
| Crash after 1–2 minutes, "insufficient memory" with RAM free | Storage backend is `Memory`; mapping table exhausted | `scripts/fix_voxy_storage.sh` — worlds created earlier keep their old config. [§4.8](docs/findings.md) |
| Crash a few frames after world load with a shaderpack | Zink renderpass-tracking bug | `ZINK_DEBUG=norp`, already set in the renderer plugin. [§4.9](docs/findings.md) |
| `GL_OUT_OF_MEMORY`, 4 GiB buffer request | Voxy sizes its geometry buffer from what the driver advertises | `ZINK_MAX_SSBO_SIZE_MB=128`, already set. [§4.4](docs/findings.md) |
| Iris refuses to load, mod resolution error | Iris/Sodium version triangle | Iris **1.11.3+**; do not downgrade Sodium, Voxy pins it. [§12](docs/findings.md) |
| LODs vanish when shaders are on | Shaderpack has no Voxy support | See [Shaders](#shaders) |

### Helper scripts

| Script | Purpose |
|---|---|
| [`scripts/collect-diagnostics.sh`](scripts/collect-diagnostics.sh) | Collect everything needed for a bug report into one **redacted** zip |
| [`scripts/fix_voxy_storage.sh`](scripts/fix_voxy_storage.sh) | Audit (`--list`) and repair the storage backend of existing worlds and servers |
| [`scripts/testloop.sh`](scripts/testloop.sh) | Configure, launch, screenshot and pull logs in one command |
| [`scripts/deploy_rocksdb_test.sh`](scripts/deploy_rocksdb_test.sh) | Deploy the RocksDB stack and verify it loaded |

Apart from the collector, these are development tools with paths assuming the original author's
setup; read before running.

---

## Reporting a problem

This has been verified on exactly **one** device. If yours behaves differently that is worth
knowing — and so is it simply working, which is what turns "should work on Adreno 7xx/8xx" into
something evidenced. Two issue templates: **Bug report** and **Device report**.

### Getting the logs — no PC needed

When the game crashes, Zalith's error screen has a **Share Logs** button. That hands the game log
to the normal Android share sheet, so you can send it straight to a GitHub issue, a chat app or
your own storage. That is the whole procedure.

Do not go hunting through `Android/data` with a file manager — Android 11 and later block access to
it anyway, and the files you would find there are the ones with the caveat below.

### What actually helps

Nearly every diagnosis in this project turned on three lines from the game log:

```
OpenGL Renderer: …     ← which driver you are really on (look for MESA_TURNIP)
OpenGL Version:  …     ← desktop GL 4.6, or ES
[VoxyRenderSystem]: …  ← whether Voxy started, and which pipeline
```

Plus your device and GPU, and which component versions you installed. The bug report template asks
for exactly these.

### ⚠️ One file to never share raw

If someone asks you for an `hs_err_pid*.log` — the JVM's native crash dump — **strip the
`--accessToken` line first**. Those files embed the game's full command line, which contains a
**live Minecraft access token** along with your username, UUID and XUID. Anyone who reads it can
act as your account until the token expires, and the file looks like an ordinary crash dump.

The launcher does not offer these for sharing, and the logs it *does* share are safe: the game log
has no token, and the launcher's own log prints `--accessToken` with the value withheld. So this
only matters if you go looking.

### For maintainers

`scripts/collect-diagnostics.sh` gathers everything — logs, device details, installed versions,
per-world storage backends, shaderpack Voxy support — into one zip with those fields stripped, and
refuses to finish if anything token-shaped survives. It needs adb, so it is a maintainer tool
rather than something to ask a tester for.

## Documentation

| Document | Contents |
|---|---|
| [docs/architecture.md](docs/architecture.md) | How the stack fits together and why each piece exists |
| [docs/building.md](docs/building.md) | Building every component from source, including the toolchain traps |
| [docs/releasing.md](docs/releasing.md) | Cutting a signed release, and the keystore that must not be lost |
| [docs/findings.md](docs/findings.md) | The nine blockers, how each was diagnosed and fixed. The reference for *why* anything here is the way it is |
| [docs/open-points.md](docs/open-points.md) | What is unfinished, unmeasured or uncertain |
| [docs/upstream-bugs.md](docs/upstream-bugs.md) | Bugs found in Voxy, Mesa and the launcher, with reproductions |
| [docs/launcher-internals.md](docs/launcher-internals.md) | How Zalith's renderer/driver/native plugin APIs actually work |
| [docs/devices.md](docs/devices.md) | Measured GL capability probe results per device |
| [docs/turnip-build.md](docs/turnip-build.md) | Building Turnip for Adreno 8xx |
| [docs/glprobe-schema.md](docs/glprobe-schema.md) | Output contract for the GL capability probe |

## Credits

- [Voxy](https://modrinth.com/mod/voxy) by Cortex
- [Zalith Launcher 2](https://github.com/ZalithLauncher/ZalithLauncher2) by MovTery
- The Kopper Zink Android port comes from the [AngelAuraMC](https://github.com/AngelAuraMC) /
  Swung0x48 Mesa fork — the GL side of this stack is their work, not this project's
- [rocksdb-android](https://github.com/marykdb/rocksdb-android) by Jurriaan Mous
- Mesa, Turnip and Zink by the Mesa project

## Licence

The original work here — documentation, scripts, the plugin projects and the compatibility mod — is
**MIT**; see [LICENSE](LICENSE). Two exceptions and one prohibition are worth knowing:

- `patches/zalith-launcher-glprobe.diff` modifies Zalith Launcher 2 and is therefore
  **GPL-3.0-or-later**, like the code it patches.
- The plugin APKs package **Mesa** (MIT) and **RocksDB** via
  [rocksdb-android](https://github.com/marykdb/rocksdb-android) (Apache-2.0). Full notices ship
  inside each APK as `assets/THIRD-PARTY-NOTICES.txt` and are also in [licenses/](licenses/). The
  RocksDB libraries are **modified** — RUNPATH set to `$ORIGIN` with patchelf, nothing else — as
  stated in that notice.
- **Voxy is All-Rights-Reserved and is never redistributed here.** `voxy-android-compat` contains no
  Voxy code: it is a Mixin mod that modifies Voxy at runtime on your own machine, and needs a
  user-supplied copy of Voxy to compile against. Get Voxy from its author.
