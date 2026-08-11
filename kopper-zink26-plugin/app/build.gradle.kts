plugins {
    id("com.android.application")
}

/*
 * Kopper Zink (Mesa 26.1.6) renderer plugin for Zalith Launcher 2.
 *
 * Zalith bundles a Kopper Zink stack built from Mesa 23.0.4. Paired with a
 * Turnip new enough to drive Adreno 8xx (26.1.6), the two disagree about image
 * layout and the presented frame comes out tiled -- 64x16 blocks read as
 * linear. This plugin supplies a GL side built from the SAME Mesa tree as the
 * Turnip driver plugin, so both halves of the modifier negotiation match.
 *
 * Uses the v1 plugin API deliberately: only a selected v1 renderer plugin gets
 * its nativeLibraryDir added to LD_LIBRARY_PATH (Launcher.getLibraryPath()),
 * which is what lets libEGL_mesa.so resolve libgallium_dri.so and libdrm.so.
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
    namespace = "com.movtery.zalithlauncher.renderer.kopperzink26"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.movtery.zalithlauncher.renderer.kopperzink26"
        minSdk = 26
        targetSdk = 35
        versionCode = 26_01_08
        versionName = "Mesa 25.0.7 fork (norp)"
        ndk { abiFilters += "arm64-v8a" }
    }

    packaging {
        jniLibs {
            // Loaded by path through LD_LIBRARY_PATH, so they must be real
            // files on disk rather than mapped out of the APK.
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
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
