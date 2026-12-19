package org.embeddedt.embeddium.render.chunk.light;

import me.jellysquid.mods.sodium.client.model.light.LightPipeline;
import me.jellysquid.mods.sodium.client.model.light.data.LightDataAccess;
import me.jellysquid.mods.sodium.client.model.light.data.QuadLightData;
import me.jellysquid.mods.sodium.client.model.quad.ModelQuadView;
import me.jellysquid.mods.sodium.mixin.features.model.QuadLighterAccessor;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraftforge.client.model.lighting.FlatQuadLighter;
import net.minecraftforge.client.model.lighting.QuadLighter;
import net.minecraftforge.client.model.lighting.SmoothQuadLighter;

/**
 * Implements an Embeddium-compatible frontend for the Forge light pipeline.
 * <p>
 * Backport of the simplified handling from Embeddium 1.0: the per-vertex math of {@link QuadLighter#process} is done
 * here directly on Embeddium's quad, calling Forge's brightness and lightmap calculations, instead of copying the quad
 * into a {@link net.minecraft.client.renderer.block.model.BakedQuad} and capturing the result with a fake vertex
 * consumer. Forge 43 has no public API for this, so the two protected methods are reached through a mixin invoker.
 */
public class ForgeLightPipeline implements LightPipeline {
    private final QuadLighter forgeLighter;
    private final QuadLighterAccessor forgeLighterAccess;
    private final BlockAndTintGetter level;

    private final float[] adjustedPosition = new float[3];
    private final byte[] normal = new byte[3];

    private long cachedPos = Long.MIN_VALUE;

    public ForgeLightPipeline(LightDataAccess cache, QuadLighter forgeLighter) {
        this.forgeLighter = forgeLighter;
        this.forgeLighterAccess = (QuadLighterAccessor) forgeLighter;
        this.level = cache.getWorld();
    }

    public static ForgeLightPipeline smooth(LightDataAccess cache) {
        return new ForgeLightPipeline(cache, new SmoothQuadLighter(new BlockColors()));
    }

    public static ForgeLightPipeline flat(LightDataAccess cache) {
        return new ForgeLightPipeline(cache, new FlatQuadLighter(new BlockColors()));
    }

    private void computeLightData(BlockPos pos) {
        long key = pos.asLong();
        if(this.cachedPos != key) {
            forgeLighter.setup(level, pos, level.getBlockState(pos));
            this.cachedPos = key;
        }
    }

    @Override
    public void calculate(ModelQuadView quad, BlockPos pos, QuadLightData out, Direction cullFace, Direction lightFace, boolean shade) {
        this.computeLightData(pos);

        byte[] normal = this.normal;
        float[] adjustedPosition = this.adjustedPosition;

        // Same as QuadLighter#process. Quads without a normal get the face normal computed from their corners.
        boolean computeFaceNormal = (quad.getForgeNormal(0) & 0xFFFFFF) == 0;
        float faceNormalX = 0, faceNormalY = 0, faceNormalZ = 0;
        if (computeFaceNormal) {
            float abX = quad.getX(1) - quad.getX(0), abY = quad.getY(1) - quad.getY(0), abZ = quad.getZ(1) - quad.getZ(0);
            float acX = quad.getX(2) - quad.getX(0), acY = quad.getY(2) - quad.getY(0), acZ = quad.getZ(2) - quad.getZ(0);
            faceNormalX = abY * acZ - abZ * acY;
            faceNormalY = abZ * acX - abX * acZ;
            faceNormalZ = abX * acY - abY * acX;
            float len = (float) Math.sqrt(faceNormalX * faceNormalX + faceNormalY * faceNormalY + faceNormalZ * faceNormalZ);
            if (len != 0) {
                faceNormalX /= len;
                faceNormalY /= len;
                faceNormalZ /= len;
            }
        }

        for (int i = 0; i < 4; i++) {
            if (computeFaceNormal) {
                normal[0] = (byte) (faceNormalX * 127);
                normal[1] = (byte) (faceNormalY * 127);
                normal[2] = (byte) (faceNormalZ * 127);
            } else {
                int packedNormal = quad.getForgeNormal(i);
                normal[0] = (byte) (packedNormal & 0xFF);
                normal[1] = (byte) ((packedNormal >> 8) & 0xFF);
                normal[2] = (byte) ((packedNormal >> 16) & 0xFF);
            }

            float nx = normal[0] / 127f, ny = normal[1] / 127f, nz = normal[2] / 127f;
            adjustedPosition[0] = quad.getX(i) - 0.5f + (nx * 0.5f);
            adjustedPosition[1] = quad.getY(i) - 0.5f + (ny * 0.5f);
            adjustedPosition[2] = quad.getZ(i) - 0.5f + (nz * 0.5f);

            // The packed light of the quad is applied later by Embeddium, so it is not mixed in here
            out.br[i] = forgeLighterAccess.embeddium$calculateBrightness(adjustedPosition) * level.getShade(nx, ny, nz, shade);
            out.lm[i] = forgeLighterAccess.embeddium$calculateLightmap(adjustedPosition, normal);
        }
    }

    @Override
    public void reset() {
        this.cachedPos = Long.MIN_VALUE;
    }
}
