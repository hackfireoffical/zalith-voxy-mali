plugins {
    id("com.android.application")
}

/*
 * Zink env-tweak renderer plugin for Zalith Launcher 2 (v2 plugin API).
 *
 * Ships no native code at all -- it exists purely to attach environment
 * variables to the launcher's existing Kopper Zink renderer, so Mesa/Turnip
 * options can be A/B tested from the renderer settings UI.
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
    namespace = "com.movtery.zalithlauncher.renderer.zinkenv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.movtery.zalithlauncher.renderer.zinkenv"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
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
