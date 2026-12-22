package org.embeddedt.embeddium.compat.fusion;

import com.mojang.math.Vector3f;
import net.caffeinemc.mods.sodium.api.util.ColorARGB;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.fml.loading.LoadingModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Consumer;

/**
 * Embeddium: terrain support for Fusion (connected textures, block model modifiers).
 *
 * <p>Fusion's Embeddium mixin targets {@code me.jellysquid.mods.sodium.client.render.pipeline.BlockRenderer}, a class
 * this Embeddium no longer has, so it is silently skipped. It does two things that are done here instead: it gives
 * every model added by a block model modifier its own random offset, and it colors quads whose texture asks for biome
 * tinting.</p>
 *
 * <p>Fusion is not a compile dependency; everything is looked up once by name.</p>
 */
public final class FusionCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("Embeddium-FusionCompat");

    /** The tint index Fusion gives to quads that are tinted by their texture. */
    private static final int FUSION_TINT_INDEX = 39216;

    /** Draws one of the models of a modified block. */
    @FunctionalInterface
    public interface ModelRenderer {
        void render(BakedModel model, ModelData modelData, Vec3 offset);
    }

    private static final Handles HANDLES = findHandles();

    /**
     * @param modifierModel      BlockModelModifierBakedModel
     * @param newModels          new ModelsByRandomOffset()
     * @param setContext         void ModelsByRandomOffset.setContext(BlockPos, Vec3)
     * @param foreach            void ModelsByRandomOffset.foreach(Consumer)
     * @param reset              void ModelsByRandomOffset.reset()
     * @param collectByOffset    void BlockModelModifierBakedModel.collectByOffset(...)
     * @param getOffset          Vector3f ModelsByRandomOffset.Entry.getOffset()
     * @param getTextureInstance static TextureInstance SpriteHelper.getTextureInstance(TextureAtlasSprite)
     * @param getCustomData      Object TextureInstance.getCustomData()
     * @param textureData        BaseTextureData
     * @param getTinting         QuadTinting BaseTextureData.getTinting()
     * @param getColor           static int QuadTintingHelper.getColor(...)
     */
    private record Handles(Class<?> modifierModel, MethodHandle newModels, MethodHandle setContext, MethodHandle foreach,
                           MethodHandle reset, MethodHandle collectByOffset, MethodHandle getOffset,
                           MethodHandle getTextureInstance, MethodHandle getCustomData, Class<?> textureData,
                           MethodHandle getTinting, MethodHandle getColor) {
    }

    private FusionCompat() {
    }

    private static Handles findHandles() {
        if (LoadingModList.get().getModFileById("fusion") == null) {
            return null;
        }

        try {
            var lookup = MethodHandles.publicLookup();
            String root = "com.supermartijn642.fusion.";
            Class<?> modifierModel = Class.forName(root + "model.modifiers.block.BlockModelModifierBakedModel");
            Class<?> models = Class.forName(root + "model.modifiers.block.ModelsByRandomOffset");
            Class<?> entry = Class.forName(root + "model.modifiers.block.ModelsByRandomOffset$Entry");
            Class<?> spriteHelper = Class.forName(root + "api.texture.SpriteHelper");
            Class<?> textureInstance = Class.forName(root + "api.texture.custom.TextureInstance");
            Class<?> textureData = Class.forName(root + "api.texture.types.base.BaseTextureData");
            Class<?> tinting = Class.forName(root + "api.texture.types.base.BaseTextureData$QuadTinting");
            Class<?> tintingHelper = Class.forName(root + "texture.QuadTintingHelper");

            var handles = new Handles(
                    modifierModel,
                    lookup.findConstructor(models, MethodType.methodType(void.class)),
                    lookup.findVirtual(models, "setContext", MethodType.methodType(void.class, BlockPos.class, Vec3.class)),
                    lookup.findVirtual(models, "foreach", MethodType.methodType(void.class, Consumer.class)),
                    lookup.findVirtual(models, "reset", MethodType.methodType(void.class)),
                    lookup.findVirtual(modifierModel, "collectByOffset", MethodType.methodType(void.class, models,
                            BlockAndTintGetter.class, BlockPos.class, BlockState.class, ModelData.class)),
                    lookup.findVirtual(entry, "getOffset", MethodType.methodType(Vector3f.class)),
                    lookup.findStatic(spriteHelper, "getTextureInstance", MethodType.methodType(textureInstance, TextureAtlasSprite.class))
                            .asType(MethodType.methodType(Object.class, TextureAtlasSprite.class)),
                    lookup.findVirtual(textureInstance, "getCustomData", MethodType.methodType(Object.class))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    textureData,
                    lookup.findVirtual(textureData, "getTinting", MethodType.methodType(tinting))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    lookup.findStatic(tintingHelper, "getColor", MethodType.methodType(int.class, tinting,
                            BlockState.class, BlockAndTintGetter.class, BlockPos.class))
                            .asType(MethodType.methodType(int.class, Object.class, BlockState.class, BlockAndTintGetter.class, BlockPos.class)));
            LOGGER.info("Fusion model hooks found");
            return handles;
        } catch (Throwable t) {
            LOGGER.error("Fusion is installed, but its model classes were not found. Random offsets and tinting of Fusion models may be wrong.", t);
            return null;
        }
    }

    /**
     * @return true if the model comes from a Fusion block model modifier and must be drawn with a {@link Renderer}
     */
    public static boolean isModifierModel(BakedModel model) {
        return HANDLES != null && HANDLES.modifierModel.isInstance(model);
    }

    /**
     * @return the ABGR color Fusion wants for this quad, or {@code fallback} if the quad isn't tinted by Fusion
     */
    public static int getQuadTint(BakedQuad quad, BlockState state, BlockAndTintGetter level, BlockPos pos, int fallback) {
        try {
            Object texture = (Object) HANDLES.getTextureInstance.invokeExact(quad.getSprite());

            if (texture == null) {
                return fallback;
            }

            Object data = (Object) HANDLES.getCustomData.invokeExact(texture);

            if (!HANDLES.textureData.isInstance(data)) {
                return fallback;
            }

            Object tinting = (Object) HANDLES.getTinting.invokeExact(data);

            if (tinting == null) {
                return fallback;
            }

            return ColorARGB.toABGR((int) HANDLES.getColor.invokeExact(tinting, state, level, pos));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /**
     * @return true if {@link #getQuadTint} has to be asked for the color of quads with this tint index
     */
    public static boolean isFusionTint(int tintIndex) {
        return tintIndex == FUSION_TINT_INDEX && HANDLES != null;
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof Error e) {
            throw e;
        }

        return t instanceof RuntimeException e ? e : new RuntimeException(t);
    }

    /**
     * Splits the model of a modified block into its parts. Not thread-safe, each block renderer has its own.
     */
    public static final class Renderer {
        private final Object models;

        public Renderer() {
            try {
                this.models = HANDLES.newModels.invoke();
            } catch (Throwable t) {
                throw rethrow(t);
            }
        }

        public void render(BlockAndTintGetter level, BlockPos pos, BlockState state, BakedModel model, ModelData modelData, ModelRenderer renderer) {
            try {
                HANDLES.setContext.invoke(this.models, pos, state.getOffset(level, pos));

                try {
                    HANDLES.collectByOffset.invoke(model, this.models, level, pos, state, modelData);

                    Consumer<BakedModel> consumer = entry -> {
                        Vector3f offset;

                        try {
                            offset = (Vector3f) HANDLES.getOffset.invoke(entry);
                        } catch (Throwable t) {
                            throw rethrow(t);
                        }

                        renderer.render(entry, entry.getModelData(level, pos, state, ModelData.EMPTY),
                                new Vec3(offset.x(), offset.y(), offset.z()));
                    };

                    HANDLES.foreach.invoke(this.models, consumer);
                } finally {
                    HANDLES.reset.invoke(this.models);
                }
            } catch (Throwable t) {
                throw rethrow(t);
            }
        }
    }
}
