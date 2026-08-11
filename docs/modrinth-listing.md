# Modrinth listing

Copy for the [`voxy-android-compatibility`](https://modrinth.com/project/voxy-android-compatibility)
project page.

Modrinth projects are human-moderated, so the first submission is manual — create it with the
fields below and upload the jar from the GitHub release.

To automate later versions, add `MODRINTH_TOKEN` as a repository **secret** (a Modrinth PAT with
`create_version`) and `MODRINTH_PROJECT_ID` as a repository **variable**. The release workflow then
publishes every tagged version; it stays inert until that variable exists, so nothing breaks in the
meantime.

| Field | Value |
|---|---|
| Name | Voxy Android Compatibility |
| Slug | `voxy-android-compatibility` |
| Summary | Makes Voxy work on Android under Zalith Launcher 2. Requires companion plugin APKs. |
| Categories | Optimization, Utility |
| Environment | Client-side required, server-side unsupported |
| Licence | MIT |
| Source | `https://github.com/LXK-98/zalith-voxy` |
| Issues | `https://github.com/LXK-98/zalith-voxy/issues` |

Only the mod jar is published here. The APKs stay on GitHub, and Voxy itself is never
redistributed anywhere.

---

## Description

> ## Voxy Android Compatibility
>
> A small compatibility mod that lets [Voxy](https://modrinth.com/mod/voxy) run on **Android**,
> under [Zalith Launcher 2](https://github.com/ZalithLauncher/ZalithLauncher2).
>
> ---
>
> ### ⚠️ Do not ask Voxy or Zalith for support with this
>
> This is an unofficial, independent compatibility mod. It is **not affiliated with, endorsed by, or
> supported by** either project.
>
> - **Voxy's author does not support PojavLauncher-family launchers**, including Zalith, and has
>   said so explicitly. Do not open Voxy issues about Android, and do not ask for help there.
> - **Zalith Launcher's maintainers did not build this stack** and are not responsible for it.
>
> If something goes wrong, bring it
> [here](https://github.com/LXK-98/zalith-voxy/issues) — not to them. Please only report a problem
> to Voxy or Zalith if you can reproduce it **without** this mod and its companion plugins
> installed.
>
> ---
>
> ### This mod does nothing on its own
>
> Voxy needs desktop OpenGL 4.6, which Android does not have. Supplying it takes a whole graphics
> stack, shipped as three companion APKs that Modrinth cannot host. **Install them from
> [the GitHub release](https://github.com/LXK-98/zalith-voxy/releases) or this mod will not help
> you.**
>
> On desktop this mod deliberately does nothing at all — it defers to Voxy's own behaviour, so
> there is no reason to install it there.
>
> ### What it fixes
>
> Two things that stop Voxy on Android, both in Voxy's own code:
>
> - **`libc.so.6`** — Voxy loads the glibc library name, which does not exist on Android's Bionic.
>   It means to tolerate the failure but catches `Exception` while the failure is an `Error`, so it
>   kills the game during startup. This routes it into the fallback Voxy already wrote.
> - **Storage backend** — Voxy defaults new worlds to RocksDB with ZSTD compression, whose native
>   libraries are not built for Android, so world loading hangs. This defaults Android worlds to
>   plain RocksDB, whose natives the companion plugin supplies.
>
> ### Requirements
>
> | | |
> |---|---|
> | GPU | **Adreno 7xx/8xx**, arm64. Mali and PowerVR will not work |
> | Launcher | Zalith Launcher 2 |
> | Mods | Voxy 0.2.18-beta, Sodium **0.9.1** exactly, Fabric API |
> | Also required | the three plugin APKs from GitHub |
>
> Tested on one device: AYN Odin 3, Adreno 830, Android 15. Everything else is unproven — reports
> are welcome.
