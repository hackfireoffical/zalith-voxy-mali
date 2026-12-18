package in.alexkarl.zalithvoxy.androidcompat.mixin;

import me.cortex.voxy.client.core.gl.Capabilities;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reports the exact two OpenGL entry points Voxy 0.2.18-beta uses for its support gate.
 * This is diagnostic only: it never changes a capability or Voxy's decision.
 */
@Mixin(targets = "me.cortex.voxy.client.VoxyClient", remap = false)
public abstract class VoxyCapabilityReportMixin {
    @Inject(method = "initVoxyClient", at = @At("HEAD"), remap = false)
    private static void voxyandroidcompat$reportCapabilities(CallbackInfo ci) {
        GLCapabilities gl = GL.getCapabilities();
        Capabilities voxy = Capabilities.INSTANCE;
        System.out.println("[Voxy Android Compat] Renderer=" + GL11Strings.string(0x1F00)
            + " | GL=" + GL11Strings.string(0x1F02)
            + " | GLSL=" + GL11Strings.string(0x8B8C));
        System.out.println("[Voxy Android Compat] Voxy gate: compute=" + voxy.compute
            + " (glDispatchComputeIndirect=" + (gl.glDispatchComputeIndirect != 0L) + ")"
            + ", indirectParameters=" + voxy.indirectParameters
            + " (glMultiDrawElementsIndirectCountARB=" + (gl.glMultiDrawElementsIndirectCountARB != 0L) + ")"
            + ", brokenDepthSampler=" + voxy.hasBrokenDepthSampler);
        System.out.println("[Voxy Android Compat] Related GL flags: ARB_compute_shader="
            + gl.GL_ARB_compute_shader + ", ARB_indirect_parameters="
            + gl.GL_ARB_indirect_parameters + ", ARB_shader_draw_parameters="
            + gl.GL_ARB_shader_draw_parameters + ", ARB_buffer_storage="
            + gl.GL_ARB_buffer_storage + ", ARB_direct_state_access="
            + gl.GL_ARB_direct_state_access + ", ARB_shader_image_load_store="
            + gl.GL_ARB_shader_image_load_store);
    }

    private static final class GL11Strings {
        private static String string(int name) {
            String value = org.lwjgl.opengl.GL11.glGetString(name);
            return value == null ? "<null>" : value;
        }
    }
}
