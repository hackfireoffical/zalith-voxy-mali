# prebuilt/

Local build inputs. Almost nothing here is committed — see `.gitignore`.

| Path | Committed? | What it is |
|---|---|---|
| `verify-harness/` | yes | `V.java` — hands a class to the real JVM verifier. Run with **Java 25**: `java -cp verify-harness:<voxy.jar> V`. A JDK 21 JVM aborts on the class-file version before verifying anything, and so silently proves nothing |
| `voxy-*.jar` | **no** | **You supply this.** `voxy-android-compat` compiles against Voxy's classes, and Voxy is All-Rights-Reserved, so no copy is vendored and none may be redistributed. Drop the release here, or build with `-PvoxyJar=/path/to/voxy.jar`. It is `compileOnly` — needed to compile, never shipped |

## Deliberately removed

Three files used to live here and were deleted when the repository was prepared for publication:

- **the bytecode-patched Voxy jar** — a modified copy of an All-Rights-Reserved work, which must not
  be redistributed. It is also obsolete: `voxy-android-compat` does the same fix at runtime, and the
  **stock** Voxy release is what runs now.
- **the script that produced it** — obsolete for the same reason. The analysis behind it is kept in
  [findings.md](../docs/findings.md) §4.1, because that is the basis of the upstream bug report.
- **a throwaway debug keystore** — keystores do not belong in version control, even throwaway ones.
  Generate your own; [building.md](../docs/building.md) has the `keytool` line.

A stale `voxy-world-config.json` was also dropped: it configured the `Memory` storage backend, which
is now the backend that *crashes* (findings.md §4.8). Use `scripts/fix_voxy_storage.sh` instead.
