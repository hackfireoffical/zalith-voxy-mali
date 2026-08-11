package in.alexkarl.zalithvoxy.androidcompat.mixin;

import org.lwjgl.system.APIUtil;
import org.lwjgl.system.SharedLibrary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Makes Voxy's {@code ThreadUtils} static initialiser survive Bionic.
 *
 * <p>{@code ThreadUtils.<clinit>} calls {@code APIUtil.apiCreateLibrary("libc.so.6")} -- the glibc
 * soname, which does not exist on Android. Voxy intends to tolerate that failure: the call sits in
 * a try block whose handler logs and leaves {@code schedSetaffinity} at 0. But the handler catches
 * {@code Exception}, while LWJGL throws {@link UnsatisfiedLinkError}, an {@link Error}. The error
 * escapes the static initialiser and kills the game before the main menu.
 *
 * <p>Rather than widen the catch -- which a mixin cannot do, an exception table being structure
 * rather than instructions -- this redirects the failing call and rethrows anything it throws as an
 * unchecked <em>Exception</em>. Voxy's own handler then runs exactly as its author intended, and
 * the fallback path is Voxy's, not ours.
 *
 * <p>This replaces the bytecode-patched jar described in findings.md section 4.1, so the stock
 * Voxy release can be used and the patch does not have to be reapplied on every Voxy update.
 *
 * <p>Upstream fix is one word: catch {@code Throwable}. Until then this affects every Bionic and
 * musl system, not just Android.
 */
@Mixin(targets = "me.cortex.voxy.common.util.ThreadUtils", remap = false)
public class ThreadUtilsMixin {

    @Redirect(
        method = "<clinit>",
        at = @At(
            value = "INVOKE",
            target = "Lorg/lwjgl/system/APIUtil;apiCreateLibrary(Ljava/lang/String;)Lorg/lwjgl/system/SharedLibrary;"
        ),
        remap = false
    )
    private static SharedLibrary voxyandroidcompat$survivableLibcLoad(String name) {
        try {
            return APIUtil.apiCreateLibrary(name);
        } catch (Throwable t) {
            // Voxy catches Exception here and falls back to schedSetaffinity = 0. Handing it an
            // Exception is what lets that happen; the cause is preserved for the log line Voxy
            // itself writes.
            throw new IllegalStateException("Voxy tried to load " + name
                + ", which does not exist on this platform (Android/Bionic)", t);
        }
    }
}
