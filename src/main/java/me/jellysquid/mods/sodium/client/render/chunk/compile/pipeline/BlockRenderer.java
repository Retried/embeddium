package me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline;

import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.client.compat.ccl.SinkingVertexBuilder;
import me.jellysquid.mods.sodium.client.model.color.ColorProvider;
import me.jellysquid.mods.sodium.client.model.color.ColorProviderRegistry;
import me.jellysquid.mods.sodium.client.model.light.LightMode;
import me.jellysquid.mods.sodium.client.model.light.LightPipeline;
import me.jellysquid.mods.sodium.client.model.light.LightPipelineProvider;
import me.jellysquid.mods.sodium.client.model.light.data.QuadLightData;
import me.jellysquid.mods.sodium.client.model.quad.BakedQuadView;
import me.jellysquid.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import me.jellysquid.mods.sodium.client.model.quad.properties.ModelQuadFlags;
import me.jellysquid.mods.sodium.client.model.quad.properties.ModelQuadOrientation;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import me.jellysquid.mods.sodium.client.render.chunk.compile.buffers.ChunkModelBuilder;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.material.DefaultMaterials;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.material.Material;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import me.jellysquid.mods.sodium.client.util.DirectionUtil;
import me.jellysquid.mods.sodium.client.util.ModelQuadUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;
import org.embeddedt.embeddium.api.BlockRendererRegistry;
import org.embeddedt.embeddium.compat.fusion.FusionCompat;
import org.embeddedt.embeddium.compat.snowrealmagic.SnowRealMagicCompat;
import org.embeddedt.embeddium.api.model.EmbeddiumBakedModelExtension;
import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevel;
import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevelHolder;
import org.embeddedt.embeddium.render.ShaderModBridge;
import org.embeddedt.embeddium.render.chunk.ChunkColorWriter;
import org.embeddedt.embeddium.render.frapi.FRAPIModelUtils;
import org.embeddedt.embeddium.render.frapi.FRAPIQuadCollector;
import org.embeddedt.embeddium.render.frapi.FRAPIRenderHandler;

import java.util.Arrays;
import java.util.List;

/**
 * The Embeddium equivalent to vanilla's ModelBlockRenderer. This is the primary component of the chunk meshing logic;
 * it is responsible for accepting {@link BlockRenderContext} and generating the appropriate geometry.
 * <p>
 * This class does not need to be thread-safe, as a separate instance is allocated per meshing thread.
 */
public class BlockRenderer {
    private static final PoseStack EMPTY_STACK = new PoseStack();
    private final RandomSource random = new SingleThreadedRandomSource(42L);

    private final ColorProviderRegistry colorProviderRegistry;
    private final BlockOcclusionCache occlusionCache;

    private final QuadLightData quadLightData = new QuadLightData();

    private final LightPipelineProvider lighters;

    private final ChunkVertexEncoder.Vertex[] vertices = ChunkVertexEncoder.Vertex.uninitializedQuad();

    private final boolean useAmbientOcclusion;

    private final int[] quadColors = new int[4];

    /**
     * The list of registered custom block renderers. These may augment or fully bypass the model system for the
     * block.
     */
    private final List<BlockRendererRegistry.Renderer> customRenderers = new ObjectArrayList<>();

    private final SinkingVertexBuilder sinkingVertexBuilder = new SinkingVertexBuilder();

    private final FRAPIRenderHandler fabricModelRenderingHandler;

    /** Collects quads of FRAPI models (e.g. from Reforgium) when there is no FRAPI render handler; created on first use */
    private FRAPIQuadCollector frapiQuadCollector;

    /** Splits models changed by Fusion's block model modifiers into their parts; created on first use */
    private FusionCompat.Renderer fusionRenderer;

    private final ChunkColorWriter colorEncoder = ChunkColorWriter.get();

    /**
     * If {@code true}, the {@link #QUAD_RENDER_PASS_OPTIMIZATION} flag will be enabled.
     */
    private final boolean enableRenderPassOptimization;

    /**
     * No changes should be applied when rendering quads.
     */
    private static final int QUAD_FLAGS_NONE = 0x0;
    /**
     * If specified, the MC-138211 quad reorienting fix should be applied during emission of quad geometry.
     * This fix must be disabled with certain modded models that use superimposed quads, as it can alter the triangulation
     * of some layers but not others, resulting in Z-fighting.
     */
    private static final int QUAD_REORIENTING = 0x1;
    /**
     * If specified, quads will be placed in differing render passes than what is specified. This can help avoid
     * GPU bottlenecks by running the fragment shader on pixels which aren't visible anyway.
     * @see <a href="https://www.khronos.org/opengl/wiki/Early_Fragment_Test">Early Fragment Test</a>
     */
    private static final int QUAD_RENDER_PASS_OPTIMIZATION = 0x2;
    /**
     * If specified, all changes should be applied when rendering quads.
     */
    private static final int QUAD_FLAGS_ALL = QUAD_REORIENTING | QUAD_RENDER_PASS_OPTIMIZATION;

    /**
     * Quad flags used to control how quads are emitted/rendered.
     * These take the values of the {@code QUAD_} constants specified in this class.
     */
    private int quadRenderingFlags = QUAD_FLAGS_NONE;

    public BlockRenderer(ColorProviderRegistry colorRegistry, LightPipelineProvider lighters) {
        this.colorProviderRegistry = colorRegistry;
        this.lighters = lighters;

        this.occlusionCache = new BlockOcclusionCache();
        this.useAmbientOcclusion = Minecraft.useAmbientOcclusion();
        this.fabricModelRenderingHandler = null;
        this.enableRenderPassOptimization = SodiumClientMod.options().performance.useRenderPassOptimization && !ShaderModBridge.areShadersEnabled();
    }

    /**
     * Renders all geometry for a block into the given chunk build buffers.
     * @param ctx the context for the current block being rendered
     * @param buffers the buffer to output geometry to
     */
    public void renderModel(BlockRenderContext ctx, ChunkBuildBuffers buffers) {
        // Snow! Real Magic's snowy blocks are drawn by its own hook (its Rubidium mixin target no longer exists)
        if (SnowRealMagicCompat.shouldRedirect(ctx.state())) {
            this.renderSnowRealMagic(ctx, buffers);
            return;
        }

        // Each part of a model changed by a Fusion block model modifier can have its own offset
        if (FusionCompat.isModifierModel(ctx.model())) {
            this.renderFusionModel(ctx, buffers);
            return;
        }

        this.renderModel(ctx, buffers, ctx.state().getOffset(ctx.localSlice(), ctx.pos()));
    }

    private void renderModel(BlockRenderContext ctx, ChunkBuildBuffers buffers, Vec3 renderOffset) {
        var material = DefaultMaterials.forRenderLayer(ctx.renderLayer());
        var meshBuilder = buffers.get(material);

        ColorProvider<BlockState> colorizer = this.colorProviderRegistry.getColorProvider(ctx.state().getBlock());

        LightMode mode = this.getLightingMode(ctx.state(), ctx.model(), ctx.localSlice(), ctx.pos(), ctx.renderLayer());
        LightPipeline lighter = this.lighters.getLighter(mode);

        // Process custom renderers
        customRenderers.clear();
        BlockRendererRegistry.instance().fillCustomRenderers(customRenderers, ctx);

        if(!customRenderers.isEmpty()) {
            for (BlockRendererRegistry.Renderer customRenderer : customRenderers) {
                sinkingVertexBuilder.reset();
                BlockRendererRegistry.RenderResult result = customRenderer.renderBlock(ctx, random, sinkingVertexBuilder);
                sinkingVertexBuilder.flush(meshBuilder, material, ctx.origin());
                if (result == BlockRendererRegistry.RenderResult.OVERRIDE) {
                    return;
                }
            }
        }

        // Delegate FRAPI models to their pipeline. The 1.19.2 backport has no Indigo-based FRAPI render handler, so
        // models that need FRAPI (e.g. Connectedness connected textures through Reforgium) are run through a small
        // FRAPI context that hands their quads back to the normal quad pipeline, all render layers at once.
        if (FRAPIModelUtils.isFRAPIModel(ctx.model())) {
            if (this.fabricModelRenderingHandler != null) {
                this.fabricModelRenderingHandler.reset();
                this.fabricModelRenderingHandler.renderEmbeddium(ctx, ctx.stack(), random);
                this.fabricModelRenderingHandler.flush(buffers, ctx.origin());
            } else {
                this.renderFRAPIModel(ctx, buffers, colorizer, renderOffset);
            }
            return;
        }

        var nullCullfaceFlags = QUAD_FLAGS_ALL;

        for (Direction face : DirectionUtil.ALL_DIRECTIONS) {
            List<BakedQuad> quads = this.getGeometry(ctx, face);

            if (!quads.isEmpty() && this.isFaceVisible(ctx, face)) {
                this.quadRenderingFlags = QUAD_FLAGS_ALL;
                this.renderQuadList(ctx, material, lighter, colorizer, renderOffset, buffers, meshBuilder, quads, face);
                nullCullfaceFlags &= this.quadRenderingFlags;
            }
        }

        List<BakedQuad> all = this.getGeometry(ctx, null);

        if (!all.isEmpty()) {
            this.quadRenderingFlags = nullCullfaceFlags;
            this.renderQuadList(ctx, material, lighter, colorizer, renderOffset, buffers, meshBuilder, all, null);
        }
    }

    private void renderFusionModel(BlockRenderContext ctx, ChunkBuildBuffers buffers) {
        if (this.fusionRenderer == null) {
            this.fusionRenderer = new FusionCompat.Renderer();
        }

        final BakedModel ownModel = ctx.model();
        final ModelData ownModelData = ctx.modelData();

        try {
            this.fusionRenderer.render(ctx.localSlice(), ctx.pos(), ctx.state(), ownModel, ownModelData, (model, modelData, offset) -> {
                ctx.swap(model, modelData);
                this.renderModel(ctx, buffers, offset);
            });
        } finally {
            ctx.swap(ownModel, ownModelData);
        }
    }

    private void renderSnowRealMagic(BlockRenderContext ctx, ChunkBuildBuffers buffers) {
        final BlockState ownState = ctx.state();
        final BakedModel ownModel = ctx.model();
        final RenderType ownLayer = ctx.renderLayer();

        this.random.setSeed(ctx.seed());

        SnowRealMagicCompat.render(ctx.localSlice(), ctx.pos(), ownState, ctx.modelData(), ownLayer, this.random,
                (state, layer, cull, model, yOffset) -> {
                    try {
                        return this.renderExtraModel(ctx, buffers, state, model, layer, cull, yOffset);
                    } finally {
                        ctx.swap(ownState, ownModel, ownLayer);
                    }
                });
    }

    /**
     * Draws {@code model} for {@code state} at the context's position, moved up by {@code yOffset}.
     */
    private boolean renderExtraModel(BlockRenderContext ctx, ChunkBuildBuffers buffers, BlockState state, BakedModel model,
                                     RenderType layer, boolean cull, double yOffset) {
        var random = this.random;
        random.setSeed(ctx.seed());

        if (model == null || !model.getRenderTypes(state, random, ctx.modelData()).contains(layer)) {
            return false;
        }

        ctx.swap(state, model, layer);

        var material = DefaultMaterials.forRenderLayer(layer);
        var meshBuilder = buffers.get(material);
        ColorProvider<BlockState> colorizer = this.colorProviderRegistry.getColorProvider(state.getBlock());
        LightPipeline lighter = this.lighters.getLighter(this.getLightingMode(state, model, ctx.localSlice(), ctx.pos(), layer));
        Vec3 renderOffset = state.getOffset(ctx.localSlice(), ctx.pos()).add(0.0D, yOffset, 0.0D);

        boolean rendered = false;

        for (Direction face : DirectionUtil.ALL_DIRECTIONS) {
            List<BakedQuad> quads = this.getGeometry(ctx, face);

            if (!quads.isEmpty() && (!cull || this.isFaceVisible(ctx, face))) {
                this.quadRenderingFlags = QUAD_FLAGS_NONE;
                this.renderQuadList(ctx, material, lighter, colorizer, renderOffset, buffers, meshBuilder, quads, face);
                rendered = true;
            }
        }

        List<BakedQuad> all = this.getGeometry(ctx, null);

        if (!all.isEmpty()) {
            this.quadRenderingFlags = QUAD_FLAGS_NONE;
            this.renderQuadList(ctx, material, lighter, colorizer, renderOffset, buffers, meshBuilder, all, null);
            rendered = true;
        }

        return rendered;
    }

    /**
     * @return true if {@link #renderModel} renders every render layer of this model in one call, so the caller must
     * call it only once per block (with the model's first render layer)
     */
    public boolean rendersAllLayersAtOnce(BakedModel model) {
        return this.fabricModelRenderingHandler == null && FRAPIModelUtils.isFRAPIModel(model);
    }

    private void renderFRAPIModel(BlockRenderContext ctx, ChunkBuildBuffers buffers, ColorProvider<BlockState> colorizer, Vec3 renderOffset) {
        FRAPIQuadCollector collector = this.frapiQuadCollector;
        if (collector == null) {
            this.frapiQuadCollector = collector = new FRAPIQuadCollector();
        }

        collector.collect(ctx.localSlice(), ctx.state(), ctx.pos(), ctx.model(), ctx.modelData(), ctx.renderLayer(), this.random, ctx.seed());

        for (int layerIndex = 0; layerIndex < collector.layerCount(); layerIndex++) {
            RenderType layer = collector.layer(layerIndex);
            var material = DefaultMaterials.forRenderLayer(layer);
            ChunkModelBuilder meshBuilder = null;
            LightPipeline lighter = null;
            var nullCullfaceFlags = QUAD_FLAGS_ALL;

            for (int f = 0; f <= DirectionUtil.ALL_DIRECTIONS.length; f++) {
                Direction face = f < DirectionUtil.ALL_DIRECTIONS.length ? DirectionUtil.ALL_DIRECTIONS[f] : null;
                List<BakedQuad> quads = collector.getQuads(layerIndex, face);

                if (quads.isEmpty() || (face != null && !this.isFaceVisible(ctx, face))) {
                    continue;
                }

                if (meshBuilder == null) {
                    meshBuilder = buffers.get(material);
                    lighter = this.lighters.getLighter(this.getLightingMode(ctx.state(), ctx.model(), ctx.localSlice(), ctx.pos(), layer));
                }

                if (face != null) {
                    this.quadRenderingFlags = QUAD_FLAGS_ALL;
                    this.renderQuadList(ctx, material, lighter, colorizer, renderOffset, buffers, meshBuilder, quads, face);
                    nullCullfaceFlags &= this.quadRenderingFlags;
                } else {
                    this.quadRenderingFlags = nullCullfaceFlags;
                    this.renderQuadList(ctx, material, lighter, colorizer, renderOffset, buffers, meshBuilder, quads, null);
                }
            }
        }
    }

    private List<BakedQuad> getGeometry(BlockRenderContext ctx, Direction face) {
        var random = this.random;
        random.setSeed(ctx.seed());

        return ctx.model().getQuads(ctx.state(), face, random, ctx.modelData(), ctx.renderLayer());
    }

    private boolean isFaceVisible(BlockRenderContext ctx, Direction face) {
        return this.occlusionCache.shouldDrawSide(ctx.state(), ctx.localSlice(), ctx.pos(), face);
    }

    private static int computeLightFlagMask(BakedQuad quad) {
        int flag = 0;

        if (quad.hasAmbientOcclusion()) {
            flag |= 1;
        }

        if (quad.isShade()) {
            flag |= 2;
        }

        return flag;
    }

    private SpriteTransparencyLevel getQuadTransparencyLevel(BakedQuadView quad) {
        if ((quad.getFlags() & ModelQuadFlags.IS_PASS_OPTIMIZABLE) == 0 || quad.getSprite() == null) {
            return SpriteTransparencyLevel.TRANSLUCENT;
        }

        return SpriteTransparencyLevelHolder.getTransparencyLevel(quad.getSprite());
    }

    private void checkQuadsHaveSameLightingConfig(List<BakedQuad> quads) {
        int quadsSize = quads.size();

        // By definition, singleton or empty lists of quads have a common lighting config. Only check larger lists
        if (quadsSize >= 2) {
            int flagMask = -1;

            var highestSeenLevel = SpriteTransparencyLevel.OPAQUE;

            // noinspection ForLoopReplaceableByForEach
            for (int i = 0; i < quadsSize; i++) {
                var quad = quads.get(i);
                int newFlag = computeLightFlagMask(quad);
                if (flagMask == -1) {
                    flagMask = newFlag;
                } else if(newFlag != flagMask) {
                    this.quadRenderingFlags &= ~QUAD_REORIENTING;
                }

                var seenLevel = getQuadTransparencyLevel((BakedQuadView)quad);

                if (seenLevel.ordinal() < highestSeenLevel.ordinal()) {
                    this.quadRenderingFlags &= ~QUAD_RENDER_PASS_OPTIMIZATION;
                } else {
                    highestSeenLevel = seenLevel;
                }
            }
        }

        if (!this.enableRenderPassOptimization) {
            this.quadRenderingFlags &= ~QUAD_RENDER_PASS_OPTIMIZATION;
        }
    }

    private ChunkModelBuilder chooseOptimalBuilder(Material defaultMaterial, ChunkBuildBuffers buffers, ChunkModelBuilder defaultBuilder, BakedQuadView quad) {
        if (defaultMaterial == DefaultMaterials.SOLID ||
            ((this.quadRenderingFlags & QUAD_RENDER_PASS_OPTIMIZATION) == 0) ||
            (quad.getFlags() & ModelQuadFlags.IS_PASS_OPTIMIZABLE) == 0 ||
            quad.getSprite() == null) {

            // No improvement possible
            return defaultBuilder;
        }

        SpriteTransparencyLevel level = SpriteTransparencyLevelHolder.getTransparencyLevel(quad.getSprite());

        if (level == SpriteTransparencyLevel.OPAQUE && defaultMaterial.pass.supportsFragmentDiscard()) {
            // Can use solid with no visual difference
            return buffers.get(DefaultMaterials.SOLID);
        } else if (level == SpriteTransparencyLevel.TRANSPARENT && defaultMaterial == DefaultMaterials.TRANSLUCENT) {
            // Can use cutout_mipped with no visual difference
            return buffers.get(DefaultMaterials.CUTOUT_MIPPED);
        } else {
            // Have to use default
            return defaultBuilder;
        }
    }

    private void renderQuadList(BlockRenderContext ctx, Material material, LightPipeline lighter, ColorProvider<BlockState> colorizer, Vec3 offset,
                                ChunkBuildBuffers buffers, ChunkModelBuilder defaultBuilder, List<BakedQuad> quads, Direction cullFace) {

        checkQuadsHaveSameLightingConfig(quads);

        // This is a very hot allocation, iterate over it manually
        // noinspection ForLoopReplaceableByForEach
        for (int i = 0, quadsSize = quads.size(); i < quadsSize; i++) {
            BakedQuadView quad = (BakedQuadView) quads.get(i);

            final var lightData = this.getVertexLight(ctx, quad.hasAmbientOcclusion() ? lighter : this.lighters.getLighter(LightMode.FLAT), cullFace, quad);
            final var vertexColors = this.getVertexColors(ctx, colorizer, quad);

            ChunkModelBuilder builder = this.chooseOptimalBuilder(material, buffers, defaultBuilder, quad);

            this.writeGeometry(ctx, builder, offset, material, quad, vertexColors, lightData);

            TextureAtlasSprite sprite = quad.getSprite();

            if (sprite != null) {
                builder.addSprite(sprite);
            }
        }
    }

    private QuadLightData getVertexLight(BlockRenderContext ctx, LightPipeline lighter, Direction cullFace, BakedQuadView quad) {
        QuadLightData light = this.quadLightData;
        lighter.calculate(quad, ctx.pos(), light, cullFace, quad.getLightFace(), quad.hasShade());

        return light;
    }

    private int[] getVertexColors(BlockRenderContext ctx, ColorProvider<BlockState> colorProvider, BakedQuadView quad) {
        final int[] vertexColors = this.quadColors;

        if (colorProvider != null && quad.hasColor()) {
            colorProvider.getColors(ctx.world(), ctx.pos(), ctx.state(), quad, vertexColors);
            // Force full alpha on all colors
            for(int i = 0; i < vertexColors.length; i++) {
                vertexColors[i] |= 0xFF000000;
            }
        } else {
            Arrays.fill(vertexColors, 0xFFFFFFFF);
        }

        if (FusionCompat.isFusionTint(quad.getColorIndex())) {
            int tint = FusionCompat.getQuadTint((BakedQuad) quad, ctx.state(), ctx.localSlice(), ctx.pos(), vertexColors[0]);
            Arrays.fill(vertexColors, tint | 0xFF000000);
        }

        return vertexColors;
    }

    private void writeGeometry(BlockRenderContext ctx,
                               ChunkModelBuilder builder,
                               Vec3 offset,
                               Material material,
                               BakedQuadView quad,
                               int[] colors,
                               QuadLightData light)
    {
        ModelQuadOrientation orientation = ((this.quadRenderingFlags & QUAD_REORIENTING) != 0) ? ModelQuadOrientation.orientByBrightness(light.br, light.lm) : ModelQuadOrientation.NORMAL;
        var vertices = this.vertices;

        ModelQuadFacing normalFace = quad.getNormalFace();

        for (int dstIndex = 0; dstIndex < 4; dstIndex++) {
            int srcIndex = orientation.getVertexIndex(dstIndex);

            var out = vertices[dstIndex];
            out.x = ctx.origin().x() + quad.getX(srcIndex) + (float) offset.x();
            out.y = ctx.origin().y() + quad.getY(srcIndex) + (float) offset.y();
            out.z = ctx.origin().z() + quad.getZ(srcIndex) + (float) offset.z();

            out.color = colorEncoder.writeColor(ModelQuadUtil.mixARGBColors(colors[srcIndex], quad.getColor(srcIndex)), light.br[srcIndex]);

            out.u = quad.getTexU(srcIndex);
            out.v = quad.getTexV(srcIndex);

            out.light = ModelQuadUtil.mergeBakedLight(quad.getLight(srcIndex), light.lm[srcIndex]);
        }

        var vertexBuffer = builder.getVertexBuffer(normalFace);
        vertexBuffer.push(vertices, material);
    }

    private LightMode getLightingMode(BlockState state, BakedModel model, BlockAndTintGetter world, BlockPos pos, RenderType renderLayer) {
        if (this.useAmbientOcclusion && model.useAmbientOcclusion(state, renderLayer)
                && (((EmbeddiumBakedModelExtension)model).useAmbientOcclusionWithLightEmission(state, renderLayer) || state.getLightEmission(world, pos) == 0)) {
            return LightMode.SMOOTH;
        } else {
            return LightMode.FLAT;
        }
    }
}
