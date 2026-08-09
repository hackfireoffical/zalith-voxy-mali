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

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    androidResources {
        // No resources to process beyond the app label.
        additionalParameters += listOf("--no-version-vectors")
    }
}
