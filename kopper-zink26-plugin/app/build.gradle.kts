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

    buildTypes { release { isMinifyEnabled = false } }
}
