# Releasing

Maintainer runbook. Cutting a release is one `git tag` — everything else is automated in
[`.github/workflows/release.yml`](../.github/workflows/release.yml).

## ⚠️ The signing keystore

Android identifies an app by its signature. **If the keystore is lost, no future release can ever
update an installed app** — every user has to uninstall and reinstall, losing whatever the package
held. There is no recovery and no appeal.

| | |
|---|---|
| File | `~/.keystores/zalith-voxy-release.jks` (**not** in this repository, ever) |
| Password | `~/.keystores/.zalith-voxy-release.pw` beside it, for local builds |
| Alias | `zalith-voxy` |
| Key | RSA 4096, valid 30 years |
| Fingerprint | `SHA1: 97:19:F3:FB:84:9D:4E:BA:2D:6D:CA:FB:B9:3A:EC:01:9D:F3:0B:D6` |

`.gitignore` refuses `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.pw` and the usual signing
property files **anywhere in the tree**, not just in one directory, so a stray copy cannot be
committed by a careless `git add -A`. CI decodes the keystore into `RUNNER_TEMP`, which is outside
the workspace and therefore out of reach of artifact upload. Verify at any time with:

```sh
git log --all --pretty=format: --name-only | sort -u | grep -iE '\.jks$|\.keystore$|\.pw$'
```

**Back it up now, somewhere that survives this machine dying** — a password manager, an encrypted
archive offsite, anything with two copies. Verify a release APK's signer any time with:

```sh
apksigner verify --print-certs <apk> | grep SHA-1
```

CI uses the same key through repository secrets, already set:
`SIGNING_KEYSTORE_B64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD`, `SIGNING_KEY_ALIAS`.
To rotate, regenerate the keystore, re-`base64 -w0` it and `gh secret set` all four — but read the
warning above first, because rotating the key is exactly the thing that breaks updates.

Missing signing material never falls back to the debug key: the build produces an **unsigned** APK,
and the workflow fails outright rather than publishing one.

## Cutting a release

```sh
git tag v0.1.0
git push origin v0.1.0
```

The workflow then fetches the prebuilt Mesa libraries and the RocksDB libraries, fetches Voxy purely
to compile against, builds and signs all four APKs plus the mod, verifies every APK carries
`CN=zalith-voxy`, refuses to continue if a Voxy jar somehow reached the artifacts, writes
`SHA256SUMS`, and creates the release using
[`.github/release-notes-preamble.md`](../.github/release-notes-preamble.md) plus generated notes.

Dry run first from the Actions tab — **Release → Run workflow** builds and signs without publishing,
and leaves the artifacts attached to the run.

## When Mesa is rebuilt

The Turnip and Kopper Zink libraries are ~35 MB of Mesa build output, kept out of git and stored as
assets on a permanent `prebuilt-libs` release. After rebuilding them per
[building.md](building.md):

```sh
scripts/prebuilt-libs.sh check      # confirm both sets are on disk
scripts/prebuilt-libs.sh publish    # upload, overwriting the existing assets
```

CI calls `scripts/prebuilt-libs.sh fetch`, which verifies `SHA256SUMS` before unpacking. The RocksDB
libraries need no such step — `scripts/fetch-rocksdb-libs.sh` pulls them from Maven and re-applies
the `$ORIGIN` RUNPATH, so they are fully reproducible.

## Modrinth

The mod jar is also published to Modrinth on a tag, once the project exists — see
[modrinth-listing.md](modrinth-listing.md). The step is inert until the `MODRINTH_PROJECT_ID`
repository variable is set, so it will not fail dry runs. Only the mod goes there; the APKs stay on
GitHub because Modrinth cannot host them.

## What is deliberately not published

- **Voxy**, in any form. It is All-Rights-Reserved. CI downloads it only as a `compileOnly`
  dependency and a guard step fails the build if a Voxy jar ends up staged for release.
- **The keystore**, and any password.

## Versioning

The tag versions the *project*; each component keeps its own `versionName`, which is what appears in
the launcher's plugin list. List them in the release notes so a bug report can name exact versions.

Bumping a plugin's `versionCode` matters more than the name: Android refuses to install an APK whose
`versionCode` is lower than the installed one, so it must only ever increase.
