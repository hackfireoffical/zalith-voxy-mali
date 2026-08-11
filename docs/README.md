# Documentation

Setup and installation live in the [top-level README](../README.md). This directory is the
background: how the stack works, how it was arrived at, and what is still open.

| Document | Read it when |
|---|---|
| [architecture.md](architecture.md) | You want to know how the pieces fit and why each one exists |
| [building.md](building.md) | You are building any component from source |
| [releasing.md](releasing.md) | You are cutting a release, or need the signing-key facts |
| [modrinth-listing.md](modrinth-listing.md) | You are publishing the mod to Modrinth |
| [findings.md](findings.md) | You want the evidence — the nine blockers, how each was diagnosed and fixed. **The reference for why anything here is the way it is** |
| [open-points.md](open-points.md) | You are looking for something to work on |
| [upstream-bugs.md](upstream-bugs.md) | You are about to file a bug against Voxy, Mesa or the launcher |
| [launcher-internals.md](launcher-internals.md) | You are working with Zalith's renderer/driver/native plugin APIs |
| [devices.md](devices.md) | You want per-device GL capability probe results |
| [turnip-build.md](turnip-build.md) | You are building or packaging Turnip specifically |
| [glprobe-schema.md](glprobe-schema.md) | You are working with the GL capability probe's output |

## Maintainer scripts

| Script | Purpose |
|---|---|
| [`../scripts/collect-diagnostics.sh`](../scripts/collect-diagnostics.sh) | Everything needed for a bug report in one **credential-redacted** zip. Needs adb; testers should use the launcher's Share Logs button instead |
| [`../scripts/fix_voxy_storage.sh`](../scripts/fix_voxy_storage.sh) | Audit (`--list`) and repair the storage backend of existing worlds and servers |
| [`../scripts/prebuilt-libs.sh`](../scripts/prebuilt-libs.sh) | Move the Mesa libraries in and out of the `prebuilt-libs` release |
| [`../scripts/fetch-rocksdb-libs.sh`](../scripts/fetch-rocksdb-libs.sh) | Fetch RocksDB's Android libraries from Maven and apply the `$ORIGIN` RUNPATH |
| [`../scripts/testloop.sh`](../scripts/testloop.sh) | Configure, launch, screenshot and pull logs in one command |
| [`../scripts/deploy_rocksdb_test.sh`](../scripts/deploy_rocksdb_test.sh) | Deploy the RocksDB stack and verify it loaded |

These assume adb and, in places, the original author's paths. Read before running.

## Three things worth knowing before trusting anything here

- **The GL capability probe renders offscreen.** It proves draw correctness, not that anything
  reaches the screen — which is exactly where the hardest bug in this project was. Probe-green
  says nothing about presentation.
- **Zalith's Kopper Zink is a fork**, not stock Mesa. Building upstream Mesa as a drop-in
  replacement does not work; see [architecture.md](architecture.md).
- **Some of these documents carry corrections.** Two conclusions in this project were confidently
  wrong for a while — the Turnip tiling was blamed on upstream when it was local build
  configuration, and a shaderpack was said to lack Voxy support when the installed *copy* was
  simply old. Both are marked in place rather than quietly edited out, because the reasoning that
  produced them is the part worth not repeating.
