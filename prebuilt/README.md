# prebuilt/

Binaries and fixtures that the build and test steps refer to. **Most of this is deliberately not
committed** — see `.gitignore`.

| File | Committed? | What it is |
|---|---|---|
| `verify-harness/` | yes | `V.java` — hands a class to the real JVM verifier. Run with **Java 25**: `java -cp verify-harness:<voxy.jar> V`. A JDK 21 JVM aborts on the class-file version before verifying anything, and so silently proves nothing |
| `voxy-world-config.json` | yes | ⚠️ **Stale.** A per-world Voxy config using the `Memory` backend, from before `rocksdb-native-plugin` existed. Memory is now the backend that *crashes* (findings.md §4.8). Use `scripts/fix_voxy_storage.sh` instead; kept only as the fallback if RocksDB ever has to be backed out |
| `voxy-0.2.18-beta-26.1.2-androidfix.jar` | **no** | The bytecode-patched Voxy jar, from before `voxy-android-compat` existed. Not ours to redistribute, and no longer needed — the compat mod does this at runtime and the **stock** Voxy release is what runs. Recreate with `scripts/patch_voxy.py <in.jar> <out.jar>` if ever needed |
| `local_debug.jks` | **no** | Throwaway keystore for building Zalith debug APKs (alias `movtery_zalith_debug`, password `localdebug`). The real debug keystore password is a repo secret. Generate your own with `keytool` and pass it as `-Pdebug_keystore_path=` |

`voxy-android-compat` compiles against the Voxy jar in this directory. If it is missing, download
Voxy 0.2.18-beta and either drop it here or point `build.gradle.kts` at your copy — it is
`compileOnly`, so only the compiler needs it.
