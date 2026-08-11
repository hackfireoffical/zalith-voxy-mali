package in.alexkarl.zalithvoxy.androidcompat;

/**
 * Is this actually Android?
 *
 * <p>Only the storage-default mixin needs to ask. Voxy's default,
 * {@code CompressionAdaptor(ZSTD) -> RocksDB}, is perfectly good on a desktop; it fails on Android
 * only because neither the ZSTD compressor's LWJGL natives nor RocksDB's are built for it. So on a
 * desktop this mod must keep its hands off and leave Voxy's own choice alone — otherwise installing
 * it silently drops the compression layer for no reason at all.
 *
 * <p>The {@code ThreadUtils} fix deliberately is <em>not</em> guarded: converting an
 * {@code UnsatisfiedLinkError} that Voxy already means to tolerate is correct on every platform,
 * and on a system where {@code libc.so.6} resolves normally the redirect simply passes the value
 * through.
 *
 * <p>Detection is deliberately cheap and dependency-free. There is no Android API to call — this
 * runs on a desktop-class JVM, not the Android runtime, so {@code android.os.Build} does not
 * exist. Zalith Launcher 2 (and the PojavLauncher family it descends from) start the JVM with
 * {@code -Dos.version=Android-<release>}, which is the clearest signal available. The filesystem
 * check is a fallback for launchers that do not set it.
 */
public final class Platform {
    private Platform() {}

    private static final boolean ANDROID = detect();

    private static boolean detect() {
        String osVersion = System.getProperty("os.version", "");
        if (osVersion.toLowerCase().contains("android")) {
            return true;
        }
        // Present on every Android device and on no ordinary desktop.
        return new java.io.File("/system/build.prop").exists();
    }

    public static boolean isAndroid() {
        return ANDROID;
    }
}
