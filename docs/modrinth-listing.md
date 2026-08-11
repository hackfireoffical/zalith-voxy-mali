# Modrinth listing

Draft copy for the `voxy-android-compat` project page, plus the setup that makes publishing
automatic afterwards.

## Before anything: is this the right home?

Two things to decide deliberately rather than discover later.

- **The mod is useless alone.** It needs three plugin APKs that Modrinth cannot host. The page has
  to lead with that or the reports will be "installed it, nothing happened".
- **Voxy's author does not support this platform.** On
  [voxy#600](https://github.com/MCRcortex/voxy/issues/600): *"pojav or anything like it is very very
  very much not supported, nor will any support or help be given."* A listing whose entire purpose
  is that platform may attract friction. That is not a reason to avoid publishing — it is a reason
  to be scrupulous about not implying Voxy endorses or supports it.

## One manual step

Modrinth projects go through human moderation before being listed, so the first submission is
yours. Create the project at <https://modrinth.com/dashboard/projects>:

| Field | Value |
|---|---|
| Name | Voxy Android Compat |
| Slug | `voxy-android-compat` |
| Summary | Makes Voxy work on Android under Zalith Launcher 2. Requires companion plugin APKs. |
| Categories | Optimization, Utility |
| Environment | Client-side required, server-side unsupported |
| Licence | MIT |
| Source | `https://github.com/LXK-98/zalith-voxy` |
| Issues | `https://github.com/LXK-98/zalith-voxy/issues` |

Then, in the repository: add `MODRINTH_TOKEN` as a **secret** (a Modrinth PAT with
`create_version`) and `MODRINTH_PROJECT_ID` as a **variable**. The workflow step is already written
and stays inert until that variable exists.

## Draft description

> ## Voxy Android Compat
>
> A small compatibility mod that lets [Voxy](https://modrinth.com/mod/voxy) run on **Android**,
> under [Zalith Launcher 2](https://github.com/ZalithLauncher/ZalithLauncher2).
>
> ### ⚠️ This mod does nothing on its own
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
> Two things that stop Voxy on Android, both in Voxy's own code and neither its author's
> responsibility to support here:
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
>
> ### Not affiliated with Voxy
>
> This is an independent compatibility mod. It contains no Voxy code and is not endorsed by or
> supported by Voxy's author, who does not support PojavLauncher-family launchers. Please do not
> take Android problems to Voxy's issue tracker; use
> [this project's](https://github.com/LXK-98/zalith-voxy/issues) instead.

## What publishing does automatically

On a `v*` tag, after the GitHub release is built and signed, `mc-publish` uploads
`voxy-android-compat-*.jar` as a **beta** version for Fabric / 26.1.2, declaring `voxy` as a
required dependency, with a changelog pointing back at the GitHub release.

Only the mod jar goes to Modrinth. The APKs stay on GitHub, and Voxy itself is never redistributed
anywhere.
