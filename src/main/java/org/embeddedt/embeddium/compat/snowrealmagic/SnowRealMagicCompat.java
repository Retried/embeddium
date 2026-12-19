package org.embeddedt.embeddium.compat.snowrealmagic;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.fml.loading.LoadingModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Proxy;
import java.util.function.Supplier;

/**
 * Embeddium: renders Snow! Real Magic's snowy blocks (a slab, stairs, fence... with snow on it).
 *
 * <p>Those blocks have no geometry of their own: their contents and the snow are drawn by a hook. For Rubidium,
 * Snow! Real Magic hooks {@code me.jellysquid.mods.sodium.client.render.pipeline.BlockRenderer}, a class this
 * Embeddium no longer has, so the blocks were invisible while still hiding the faces of their neighbours ("x-ray"
 * through snow-covered slabs). Here Embeddium calls the same hook ({@code SnowClient.renderHook}) itself and gives it
 * a {@code RenderAPI} that draws models through Embeddium's block renderer.</p>
 *
 * <p>Snow! Real Magic is not a compile dependency; everything is looked up once by name.</p>
 */
public final class SnowRealMagicCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("Embeddium-SnowRealMagicCompat");

    /** Draws a model for the hook. */
    @FunctionalInterface
    public interface ModelRenderer {
        boolean render(BlockState state, RenderType layer, boolean cull, BakedModel model, double yOffset);
    }

    private static final boolean ENABLED;
    private static final MethodHandle SHOULD_REDIRECT; // static boolean SnowClient.shouldRedirect(BlockState)
    private static final MethodHandle RENDER_HOOK; // static boolean SnowClient.renderHook(...)
    private static final ModelProperty<?> BLOCKSTATE_PROPERTY;
    private static final ModelProperty<?> OPTIONS_PROPERTY;
    private static final Object FALLBACK_OPTIONS;
    private static final Class<?> RENDER_API;

    static {
        boolean enabled = false;
        MethodHandle shouldRedirect = null, renderHook = null;
        ModelProperty<?> blockState = null, options = null;
        Object fallbackOptions = null;
        Class<?> renderApi = null;

        if (LoadingModList.get().getModFileById("snowrealmagic") != null) {
            try {
                var lookup = MethodHandles.publicLookup();
                Class<?> client = Class.forName("snownee.snow.client.SnowClient");
                Class<?> blockEntity = Class.forName("snownee.snow.block.entity.SnowBlockEntity");
                Class<?> optionsClass = Class.forName("snownee.snow.block.entity.SnowBlockEntity$Options");
                renderApi = Class.forName("snownee.snow.client.RenderAPI");

                shouldRedirect = lookup.findStatic(client, "shouldRedirect", MethodType.methodType(boolean.class, BlockState.class));
                renderHook = lookup.findStatic(client, "renderHook", MethodType.methodType(boolean.class,
                        BlockAndTintGetter.class, BlockPos.class, BlockState.class, BlockState.class, optionsClass,
                        RenderType.class, Supplier.class, boolean.class, renderApi));
                blockState = (ModelProperty<?>) blockEntity.getField("BLOCKSTATE").get(null);
                options = (ModelProperty<?>) blockEntity.getField("OPTIONS").get(null);
                fallbackOptions = client.getField("fallbackOptions").get(null);
                enabled = true;
            } catch (Throwable t) {
                LOGGER.error("Snow! Real Magic is installed, but its render hook was not found. Snowy blocks may be invisible.", t);
                enabled = false;
            }
        }

        ENABLED = enabled;
        SHOULD_REDIRECT = shouldRedirect;
        RENDER_HOOK = renderHook;
        BLOCKSTATE_PROPERTY = blockState;
        OPTIONS_PROPERTY = options;
        FALLBACK_OPTIONS = fallbackOptions;
        RENDER_API = renderApi;

        if (ENABLED) {
            LOGGER.info("Snow! Real Magic render hook found");
        }
    }

    private SnowRealMagicCompat() {
    }

    public static boolean shouldRedirect(BlockState state) {
        if (!ENABLED) {
            return false;
        }

        try {
            return (boolean) SHOULD_REDIRECT.invokeExact(state);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Same as Snow! Real Magic's own Rubidium hook: draws the snowy block at {@code pos} for {@code layer}.
     */
    public static void render(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData, RenderType layer,
                              RandomSource random, ModelRenderer renderer) {
        if (modelData == null) {
            modelData = ModelData.EMPTY;
        }

        BlockState contained = (BlockState) modelData.get(BLOCKSTATE_PROPERTY);

        if (contained == null || contained.getRenderShape() != RenderShape.MODEL) {
            contained = Blocks.AIR.defaultBlockState();
        }

        Object options = modelData.get(OPTIONS_PROPERTY);

        if (options == null) {
            options = FALLBACK_OPTIONS;
        }

        Object api = Proxy.newProxyInstance(RENDER_API.getClassLoader(), new Class<?>[] { RENDER_API }, (proxy, method, args) -> {
            switch (method.getName()) {
                case "translateYAndRender":
                    // (level, state, pos, layer, Supplier<RandomSource>, cull, model, yOffset)
                    return renderer.render((BlockState) args[1], (RenderType) args[3], (boolean) args[5], (BakedModel) args[6], (double) args[7]);
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "toString":
                    return "Embeddium RenderAPI for Snow! Real Magic";
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });

        Supplier<RandomSource> randomSupplier = () -> random;

        try {
            RENDER_HOOK.invoke(level, pos, state, contained, options, layer, randomSupplier, true, api);
        } catch (Throwable t) {
            LOGGER.error("Snow! Real Magic failed to render the block at {}", pos, t);
        }
    }
}
