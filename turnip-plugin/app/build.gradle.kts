plugins {
    id("com.android.application")
}

/*
 * Turnip driver plugin for Zalith Launcher 2 / FCL-family launchers.
 *
 * Ships a single Vulkan driver (Mesa Turnip) built for arm64 Android with the
 * KGSL kernel-mode driver. The launcher discovers this APK through
 * PluginLoader.loadAllPlugins(), which does queryIntentActivities(ACTION_MAIN)
 * and reads the application-level meta-data below, then uses this package's
 * nativeLibraryDir as DRIVER_PATH.
 *
 * There is deliberately no code here: the APK exists solely to place a native
 * library somewhere Android is willing to execute it from. An app cannot dlopen
 * a driver out of its own writable data directory, which is why downloading a
 * driver at runtime is not an option and a plugin APK is.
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
    namespace = "com.movtery.zalithlauncher.driver.turnip"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.movtery.zalithlauncher.driver.turnip"
        minSdk = 26
        targetSdk = 35
        versionCode = 26_01_06
        versionName = "Mesa 26.1.6"

        ndk {
            // The driver is arm64-only; Turnip targets 64-bit Adreno.
            abiFilters += "arm64-v8a"
        }
    }

    // The prebuilt driver is already stripped; leave it exactly as built so the
    // shipped binary matches what turnip-build.md describes.
    packaging {
        jniLibs {
            keepDebugSymbols += "**/libvulkan_freedreno.so"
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

    androidResources {
        // No resources to process beyond the app label.
        additionalParameters += listOf("--no-version-vectors")
    }
}
