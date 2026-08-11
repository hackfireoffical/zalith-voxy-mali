plugins {
    id("com.android.application")
}

/*
 * RocksDB native plugin for Zalith Launcher 2.
 *
 * Voxy's default storage backend is RocksDB, but org.rocksdb's jar ships natives
 * for linux/windows/mac only. Its NativeLibraryLoader.loadLibrary() tries
 * System.loadLibrary("rocksdbjni") -- i.e. java.library.path -- BEFORE falling
 * back to extracting from the jar, and it is that fallback which fails on
 * Android with "null was not found inside JAR".
 *
 * So no patching of Voxy or of rocksdbjni is needed: putting librocksdbjni.so
 * somewhere on java.library.path is enough. NativePluginManager adds this APK's
 * nativeLibraryDir there when the application meta-data says FCLNativePlugin.
 *
 * The libraries are the prebuilt Android build from
 * https://github.com/marykdb/rocksdb-android (io.maryk.rocksdb:rocksdb-android),
 * arm64-v8a only, with RUNPATH set to $ORIGIN -- see the manifest for why.
 */
/*
 * Release signing.
 *
 * The keystore is never committed. Supply it either way:
 *   * CI  -- SIGNING_KEYSTORE / SIGNING_STORE_PASSWORD / SIGNING_KEY_ALIAS /
 *            SIGNING_KEY_PASSWORD environment variables
 *   * local -- the same names as -P properties, or ~/.keystores/zalith-voxy-release.jks
 *
 * With none of them present, assembleRelease produces an UNSIGNED apk rather
 * than silently falling back to the debug key. Debug builds are unaffected.
 */
fun secret(name: String): String? =
    System.getenv(name) ?: (findProperty(name) as String?)

val signingKeystore: File? = secret("SIGNING_KEYSTORE")?.let { file(it) }
    ?: File(System.getProperty("user.home"), ".keystores/zalith-voxy-release.jks").takeIf { it.exists() }

// Local convenience: a password file kept beside the keystore, so a maintainer
// build needs no environment fiddling. CI always uses the env vars.
val signingPassword: String? = secret("SIGNING_STORE_PASSWORD")
    ?: File(System.getProperty("user.home"), ".keystores/.zalith-voxy-release.pw")
        .takeIf { it.exists() }?.readText()?.trim()

// Only sign when BOTH are available. Missing material yields an unsigned apk,
// which is loud at install time, rather than a build failure that blocks
// contributors who have no keystore at all.
val canSign: Boolean = signingKeystore != null && !signingPassword.isNullOrEmpty()

android {
    namespace = "com.movtery.zalithlauncher.nativeplugin.rocksdb"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.movtery.zalithlauncher.nativeplugin.rocksdb"
        minSdk = 26
        targetSdk = 35
        // Tracks the upstream RocksDB version these libraries were built from.
        versionCode = 10_04_02
        versionName = "RocksDB 10.4.2"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    packaging {
        jniLibs {
            // These are prebuilt and already patched; ship them byte for byte.
            keepDebugSymbols += "**/*.so"
            useLegacyPackaging = true
        }
    }

    signingConfigs {
        if (canSign) {
            create("release") {
                storeFile = signingKeystore
                storePassword = signingPassword
                keyAlias = secret("SIGNING_KEY_ALIAS") ?: "zalith-voxy"
                keyPassword = secret("SIGNING_KEY_PASSWORD") ?: signingPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
}
