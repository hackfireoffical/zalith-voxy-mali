package in.alexkarl.zalithvoxy.androidcompat.mixin;

import java.nio.file.Path;
import java.util.function.Predicate;
import java.util.function.Supplier;

import in.alexkarl.zalithvoxy.androidcompat.Platform;
import me.cortex.voxy.common.StorageConfigUtil;
import me.cortex.voxy.common.config.Serialization;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Replaces the storage backend Voxy defaults to when it first meets a world.
 *
 * <p>Voxy writes a storage {@code config.json} the first time it sees a world, and the default it
 * writes is hardcoded to {@code CompressionAdaptor(ZSTD) -> RocksDB}. On Android RocksDB has no
 * natives, so the world load aborts -- a stuck loading bar in singleplayer, a stuck "saving world"
 * when joining a server. There are two config locations (per world under {@code saves/} and per
 * server under {@code .voxy/saves/}) and both get the broken default, so seeding files by hand has
 * to be redone for every new world. This replaces that chore.
 *
 * <p>Only the <em>default</em> is redirected. {@code getCreateStorageConfig} still reads and
 * validates an existing {@code config.json} first and only asks the supplier when there is nothing
 * usable on disk, so a world that already has a config -- including one a user chose deliberately
 * -- is left alone.
 *
 * <p>The replacement is built by handing Voxy's own Gson the JSON Voxy itself would have written,
 * rather than by assembling its config objects from the outside. The config classes are
 * package-private with private constructors and their shape is an implementation detail; the
 * serialised form is the part Voxy actually treats as a contract, and it is already round-tripped
 * through this exact Gson instance on every load.
 *
 * <p><b>Why RocksDB, and why without the compression adaptor.</b> Voxy's own default is
 * {@code CompressionAdaptor(ZSTD) -> RocksDB}, which fails twice over on Android: the ZSTD
 * compressor needs LWJGL natives shipped for linux/windows only, and {@code rocksdbjni}'s jar
 * carries no Android natives, so its loader throws "null was not found inside JAR". The earlier
 * stopgap here was {@code Memory}, the one backend needing no natives -- but it retains every
 * ingested section in its own ~64 KiB native allocation and never evicts. That size sits just past
 * the largest class Android's scudo serves from its primary allocator, so each section becomes an
 * individual mmap; at roughly 29k live sections the process exceeds {@code vm.max_map_count}
 * (65530) and the next allocation anywhere in the JVM fails, with RAM still free. A hard crash
 * after a few minutes of flying, immune to heap tuning.
 *
 * <p>So this asks for RocksDB directly. The missing native is supplied by the separate
 * {@code rocksdb-native-plugin} APK, whose {@code nativeLibraryDir} the launcher adds to
 * {@code java.library.path}; RocksDB's loader tries {@code System.loadLibrary("rocksdbjni")}
 * before its jar fallback, so it simply finds it -- no patching of Voxy or of rocksdbjni. The
 * compression adaptor is dropped because RocksDB compresses internally with its own bundled zstd,
 * which is precisely the layer Voxy's ZSTD adaptor cannot provide here.
 *
 * <p><b>This mod does not install that plugin.</b> Without it RocksDB has no native and world load
 * fails. That is deliberate: silently falling back to Memory would trade a loud failure now for a
 * crash that looks unrelated an hour later.
 *
 * <p><b>Android only.</b> Off Android this redirect defers to Voxy's own default, because there
 * nothing is broken and overriding it would only lose the ZSTD compression layer. See
 * {@link in.alexkarl.zalithvoxy.androidcompat.Platform}.
 */
@Mixin(targets = "me.cortex.voxy.client.VoxyClientInstance", remap = false)
public class VoxyClientInstanceMixin {

    /**
     * What Voxy would write for a plain RocksDB world. Kept as the serialised form on purpose --
     * see the class comment.
     */
    private static final String ANDROID_DEFAULT_CONFIG = """
        {
          "version": 1,
          "disabled": false,
          "sectionStorageConfig": {
            "TYPE": "Serializer",
            "storage": {
              "TYPE": "RocksDB"
            }
          }
        }
        """;

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Redirect(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Lme/cortex/voxy/common/StorageConfigUtil;getCreateStorageConfig("
                + "Ljava/lang/Class;Ljava/util/function/Predicate;Ljava/util/function/Supplier;"
                + "Ljava/nio/file/Path;)Ljava/lang/Object;"
        ),
        remap = false
    )
    private static Object voxyandroidcompat$androidStorageDefault(
            Class type, Predicate verifier, Supplier voxyDefault, Path path) {

        // Off Android, Voxy's own default is the right one: RocksDB and the ZSTD
        // compressor both work there, and overriding it would quietly drop a
        // compression layer the author intended. This mod is published where
        // desktop users can install it, so the guard matters.
        if (!Platform.isAndroid()) {
            return StorageConfigUtil.getCreateStorageConfig(type, verifier, voxyDefault, path);
        }

        Supplier<Object> androidDefault =
            () -> Serialization.GSON.fromJson(ANDROID_DEFAULT_CONFIG, type);

        return StorageConfigUtil.getCreateStorageConfig(type, verifier, androidDefault, path);
    }
}
