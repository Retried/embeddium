package me.jellysquid.mods.sodium.mixin.features.model;

import net.minecraftforge.client.model.lighting.QuadLighter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Exposes the per-vertex light calculations of Forge's {@link QuadLighter}, so that Embeddium can run them on its own
 * quad data without building a {@link net.minecraft.client.renderer.block.model.BakedQuad} and a fake vertex consumer
 * for every quad (the same approach as the simplified pipeline in Embeddium 1.0).
 */
@Mixin(value = QuadLighter.class, remap = false)
public interface QuadLighterAccessor {
    @Invoker("calculateBrightness")
    float embeddium$calculateBrightness(float[] position);

    @Invoker("calculateLightmap")
    int embeddium$calculateLightmap(float[] position, byte[] normal);
}
