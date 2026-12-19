package me.jellysquid.mods.sodium.mixin.features.render.compositing;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla copies a render target to the screen by drawing a full-screen quad with the "blit_screen" shader. When
 * blending is disabled, this is just a copy, which the GPU's copy hardware can do with {@code glBlitFramebuffer}
 * without going through the rasterizer and the fragment shader.
 *
 * <p>Written for Embeddium from the description of the problem only. It can be turned off with
 * {@code mixin.features.render.compositing=false} in {@code config/embeddium-mixins.properties}.</p>
 */
@Mixin(RenderTarget.class)
public abstract class RenderTargetMixin {
    @Shadow
    public int frameBufferId;

    @Shadow
    public int width;

    @Shadow
    public int height;

    @Shadow
    public int viewWidth;

    @Shadow
    public int viewHeight;

    @Shadow
    public int filterMode;

    @Inject(method = "_blitToScreen", at = @At("HEAD"), cancellable = true)
    private void embeddium$blitWithHardwareCopy(int width, int height, boolean disableBlend, CallbackInfo ci) {
        // With blending, the source has to be combined with the destination, which needs the shader path
        if (!disableBlend || this.frameBufferId <= 0) {
            return;
        }

        // Keep the same state changes as the vanilla path, other code may rely on them
        GlStateManager._disableDepthTest();
        GlStateManager._viewport(0, 0, width, height);
        GlStateManager._disableBlend();

        int prevReadFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);

        // The vanilla quad samples [0, viewWidth] x [0, viewHeight] of the color texture and stretches it over the
        // viewport, the source rectangle here is the same. Scaling (if any) uses the target's own filter mode.
        int filter = (this.viewWidth == width && this.viewHeight == height) ? GL11.GL_NEAREST : this.filterMode;

        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, this.frameBufferId);
        GL30.glBlitFramebuffer(0, 0, this.viewWidth, this.viewHeight,
                0, 0, width, height,
                GL11.GL_COLOR_BUFFER_BIT, filter);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFramebuffer);

        ci.cancel();
    }
}
