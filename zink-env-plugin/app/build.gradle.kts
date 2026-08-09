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

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}
