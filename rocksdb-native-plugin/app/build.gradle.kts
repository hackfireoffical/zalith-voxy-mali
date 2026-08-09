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

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}
