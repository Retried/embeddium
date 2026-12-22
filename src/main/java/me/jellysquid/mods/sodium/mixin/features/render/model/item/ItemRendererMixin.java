package me.jellysquid.mods.sodium.mixin.features.render.model.item;

import me.jellysquid.mods.sodium.client.model.quad.BakedQuadView;
import me.jellysquid.mods.sodium.client.model.quad.ModelQuadView;
import me.jellysquid.mods.sodium.client.render.immediate.model.BakedModelEncoder;
import me.jellysquid.mods.sodium.client.render.texture.SpriteUtil;
import me.jellysquid.mods.sodium.client.render.vertex.VertexConsumerUtils;
import me.jellysquid.mods.sodium.client.model.color.interop.ItemColorsExtended;
import me.jellysquid.mods.sodium.client.util.DirectionUtil;
import me.jellysquid.mods.sodium.client.util.ModelQuadUtil;
import net.caffeinemc.mods.sodium.api.util.ColorARGB;
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.client.color.item.ItemColors;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;

@Mixin(ItemRenderer.class)
public class ItemRendererMixin {
    @Unique
    private final RandomSource random = new SingleThreadedRandomSource(42L);

    @Unique
    private final int[] itemVertexColors = new int[4];

    @Shadow
    @Final
    private ItemColors itemColors;

    /**
     * @reason Avoid allocations
     * @author JellySquid
     */
    @Inject(method = "renderModelLists", at = @At("HEAD"), cancellable = true)
    private void renderModelFast(BakedModel model, ItemStack itemStack, int light, int overlay, PoseStack matrixStack, VertexConsumer vertexConsumer, CallbackInfo ci) {
        if (VertexConsumerUtils.convertOrLog(vertexConsumer) == null) {
            return;
        }

        ci.cancel();

        RandomSource random = this.random;

        for (Direction direction : DirectionUtil.ALL_DIRECTIONS) {
            random.setSeed(42L);
            List<BakedQuad> quads = model.getQuads(null, direction, random);

            if (!quads.isEmpty()) {
                this.renderQuadList(matrixStack, vertexConsumer, quads, itemStack, light, overlay);
            }
        }

        random.setSeed(42L);
        List<BakedQuad> quads = model.getQuads(null, null, random);

        if (!quads.isEmpty()) {
            this.renderQuadList(matrixStack, vertexConsumer, quads, itemStack, light, overlay);
        }
    }

    /**
     * Other mods hook the calls made here. Fusion redirects {@link ModelQuadView#getColor(int)} to tint item quads (as
     * in the official Embeddium for 1.19.2), and the game doesn't start if that call isn't found. The vanilla path has
     * to keep the calls of the original method for mods that hook those.
     *
     * @reason Avoid allocations, write vertices directly
     * @author JellySquid, embeddedt
     */
    @Overwrite
    @SuppressWarnings("ForLoopReplaceableByForEach")
    public void renderQuadList(PoseStack matrixStack, VertexConsumer vertexConsumer, List<BakedQuad> quads, ItemStack itemStack, int light, int overlay) {
        PoseStack.Pose matrices = matrixStack.last();
        boolean hasStack = !itemStack.isEmpty();
        VertexBufferWriter writer = VertexConsumerUtils.convertOrLog(vertexConsumer);

        if (writer == null) {
            for (BakedQuad quad : quads) {
                int color = -1;

                if (hasStack && quad.isTinted()) {
                    color = this.itemColors.getColor(itemStack, quad.getTintIndex());
                }

                float r = (float) (color >> 16 & 255) / 255.0F;
                float g = (float) (color >> 8 & 255) / 255.0F;
                float b = (float) (color & 255) / 255.0F;
                vertexConsumer.putBulkData(matrices, quad, r, g, b, 1.0F, light, overlay, true);
            }

            return;
        }

        ItemColor colorProvider = hasStack ? ((ItemColorsExtended) this.itemColors).sodium$getColorProvider(itemStack) : null;
        int[] vertexColors = this.itemVertexColors;

        for (int i = 0; i < quads.size(); i++) {
            BakedQuad bakedQuad = quads.get(i);

            if (bakedQuad.getVertices().length < 32) {
                continue; // ignore bad quads
            }

            ModelQuadView quad = (BakedQuadView) bakedQuad;

            int color = 0xFFFFFFFF;

            if (colorProvider != null && quad.hasColor()) {
                color = ColorARGB.toABGR((colorProvider.getColor(itemStack, quad.getColorIndex())), 255);
            }

            for (int vertex = 0; vertex < 4; vertex++) {
                vertexColors[vertex] = ModelQuadUtil.mixARGBColors(quad.getColor(vertex), color);
            }

            BakedModelEncoder.writeQuadVertices(writer, matrices, quad, vertexColors, light, overlay);

            SpriteUtil.markSpriteActive(quad.getSprite());
        }
    }
}
