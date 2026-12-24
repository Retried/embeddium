package org.embeddedt.embeddium.render.frapi;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import me.jellysquid.mods.sodium.client.util.ModelQuadUtil;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.MeshBuilder;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A minimal FRAPI {@link RenderContext} for the 1.19.2 backport, which has no Indigo-based render handler. It runs a
 * FRAPI model's {@code emitBlockQuads} (applying the model's quad transforms) and turns every emitted quad back into a
 * {@link BakedQuad}, sorted by chunk render layer and cull face, so that Embeddium's normal quad pipeline can light
 * and write them. This is what connected-texture mods built on FRAPI (e.g. Connectedness, via Reforgium) need: their
 * models only produce the connected textures through {@code emitBlockQuads}, never through {@code getQuads}.
 * <p>
 * Only the public FRAPI API is used, so this works with whichever renderer is registered (Reforgium registers Indium's
 * or Indigo's). Quads are emitted into the renderer's own {@link MeshBuilder}; a proxy around its emitter applies the
 * model's quad transforms before each quad is kept. Only loaded when FRAPI is present.
 */
public class FRAPIQuadCollector implements RenderContext {
    private static final List<RenderType> LAYERS = RenderType.chunkBufferLayers();
    private static final int FACES = 7; // six directions, then the null cull face

    /** [layer][cull face ordinal, 6 = none] */
    @SuppressWarnings("unchecked")
    private final List<BakedQuad>[][] quads = new List[LAYERS.size()][FACES];

    private final ObjectArrayList<QuadTransform> transforms = new ObjectArrayList<>();
    private final RenderContext.BakedModelConsumer fallbackConsumer = new FallbackConsumer();
    private final Consumer<Mesh> meshConsumer = mesh -> mesh.forEach(quad -> {
        this.clearQuad();
        quad.copyTo(this.target);
        // Indigo's and Indium's copyTo keep the target's material
        this.target.material(quad.material());
        this.emitQuad();
    });
    private final Consumer<QuadView> meshQuadConsumer = this::addMeshQuad;

    /** The registered renderer's mesh builder and its emitter, which hold the quads of the current block */
    private MeshBuilder meshBuilder;
    private QuadEmitter target;
    private Method clearMethod;
    /** What models see as the emitter: forwards to {@link #target}, but applies transforms on emit */
    private QuadEmitter emitter;

    /** Readers for the materials of the registered renderer, created on first use */
    private MaterialReader materialReader;

    /** Materials for quads of vanilla models, by [has shade][has ambient occlusion] */
    private final RenderMaterial[][] vanillaMaterials = new RenderMaterial[2][2];

    private BlockAndTintGetter level;
    private BlockState state;
    private BlockPos pos;
    private ModelData modelData;
    private RenderType defaultLayer;
    private RandomSource random;
    private long seed;
    private final Supplier<RandomSource> randomSupplier = () -> {
        this.random.setSeed(this.seed);
        return this.random;
    };

    public FRAPIQuadCollector() {
        for (List<BakedQuad>[] layer : this.quads) {
            for (int i = 0; i < FACES; i++) {
                layer[i] = new ArrayList<>();
            }
        }
    }

    /**
     * Runs the model's FRAPI pipeline and collects its quads. Previously collected quads are discarded.
     */
    public void collect(BlockAndTintGetter level, BlockState state, BlockPos pos, BakedModel model, ModelData modelData,
                        RenderType defaultLayer, RandomSource random, long seed) {
        for (List<BakedQuad>[] layer : this.quads) {
            for (List<BakedQuad> list : layer) {
                list.clear();
            }
        }
        this.transforms.clear();

        this.level = level;
        this.state = state;
        this.pos = pos;
        this.modelData = modelData;
        this.defaultLayer = defaultLayer;
        this.random = random;
        this.seed = seed;

        if (this.meshBuilder == null) {
            this.init();
        }

        boolean built = false;
        try {
            ((FabricBakedModel) model).emitBlockQuads(level, state, pos, this.randomSupplier, this);
            Mesh mesh = this.meshBuilder.build();
            built = true;
            mesh.forEach(this.meshQuadConsumer);
        } finally {
            if (!built) {
                // Drop whatever a failed model left in the mesh builder
                this.clearQuad();
                this.meshBuilder.build();
            }
            this.transforms.clear();
            this.level = null;
            this.state = null;
            this.pos = null;
            this.modelData = null;
            this.random = null;
        }
    }

    /**
     * @return the collected quads for the given chunk layer index and cull face (null for no cull face)
     */
    public List<BakedQuad> getQuads(int layer, Direction cullFace) {
        return this.quads[layer][cullFace == null ? 6 : cullFace.ordinal()];
    }

    public int layerCount() {
        return LAYERS.size();
    }

    public RenderType layer(int index) {
        return LAYERS.get(index);
    }

    private RenderMaterial vanillaMaterial(BakedQuad quad) {
        int shade = quad.isShade() ? 1 : 0;
        int ao = quad.hasAmbientOcclusion() ? 1 : 0;
        RenderMaterial material = this.vanillaMaterials[shade][ao];
        if (material == null) {
            material = RendererAccess.INSTANCE.getRenderer().materialFinder()
                    .disableDiffuse(0, shade == 0)
                    .disableAo(0, ao == 0)
                    .find();
            this.vanillaMaterials[shade][ao] = material;
        }
        return material;
    }

    private int layerIndex(BlendMode blendMode) {
        RenderType layer = switch (blendMode) {
            case SOLID -> RenderType.solid();
            case CUTOUT_MIPPED -> RenderType.cutoutMipped();
            case CUTOUT -> RenderType.cutout();
            case TRANSLUCENT -> RenderType.translucent();
            default -> this.defaultLayer;
        };
        int index = LAYERS.indexOf(layer);
        return index >= 0 ? index : LAYERS.indexOf(this.defaultLayer);
    }

    private void init() {
        this.meshBuilder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
        this.target = this.meshBuilder.getEmitter();
        try {
            this.clearMethod = this.target.getClass().getMethod("clear");
        } catch (NoSuchMethodException e) {
            this.clearMethod = null;
        }
        QuadEmitter target = this.target;
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getName().equals("emit") && method.getParameterCount() == 0) {
                this.emitQuad();
                return proxy;
            }
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "FRAPIQuadCollector emitter";
                };
            }
            Object result;
            try {
                result = method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            // Keep fluent calls on the proxy
            return result == target ? proxy : result;
        };
        this.emitter = (QuadEmitter) Proxy.newProxyInstance(QuadEmitter.class.getClassLoader(), new Class<?>[]{QuadEmitter.class}, handler);
    }

    /** Resets the emitter's current quad, without adding it to the mesh */
    private void clearQuad() {
        if (this.clearMethod != null) {
            try {
                this.clearMethod.invoke(this.target);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** Applies the transforms to the current quad, then adds it to the mesh, or drops it if a transform rejects it */
    private void emitQuad() {
        MutableQuadView quad = this.target;
        // Iterate from the bottom of the stack, like Indigo does
        for (int i = 0; i < this.transforms.size(); i++) {
            if (!this.transforms.get(i).transform(quad)) {
                this.clearQuad();
                return;
            }
        }
        this.target.emit();
    }

    /**
     * The public material API has no getters; both Indigo's and Indium's material implementations have these methods,
     * which take the sprite index. A property that cannot be read counts as not set.
     */
    private static class MaterialReader {
        private final Class<?> materialClass;
        private final Method blendMode, emissive, disableDiffuse, disableAo, disableColorIndex;

        private MaterialReader(Class<?> materialClass) {
            this.materialClass = materialClass;
            this.blendMode = find(materialClass, "blendMode", BlendMode.class);
            this.emissive = find(materialClass, "emissive", boolean.class);
            this.disableDiffuse = find(materialClass, "disableDiffuse", boolean.class);
            this.disableAo = find(materialClass, "disableAo", boolean.class);
            this.disableColorIndex = find(materialClass, "disableColorIndex", boolean.class);
        }

        private static Method find(Class<?> cls, String name, Class<?> returnType) {
            try {
                Method method = cls.getMethod(name, int.class);
                return method.getReturnType() == returnType ? method : null;
            } catch (NoSuchMethodException e) {
                return null;
            }
        }

        private static Object read(Method method, RenderMaterial material) {
            if (method == null) {
                return null;
            }
            try {
                return method.invoke(material, 0);
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }

        private BlendMode blendMode(RenderMaterial material) {
            return read(this.blendMode, material) instanceof BlendMode mode ? mode : BlendMode.DEFAULT;
        }

        private static boolean flag(Method method, RenderMaterial material) {
            return Boolean.TRUE.equals(read(method, material));
        }
    }

    private void addMeshQuad(QuadView quad) {
        RenderMaterial material = quad.material();
        MaterialReader reader = this.materialReader;
        if (reader == null || reader.materialClass != material.getClass()) {
            this.materialReader = reader = new MaterialReader(material.getClass());
        }

        int[] vertices = new int[QuadView.VANILLA_QUAD_STRIDE];
        quad.toVanilla(0, vertices, 0, false);

        boolean emissive = MaterialReader.flag(reader.emissive, material);
        for (int i = 0; i < 4; i++) {
            int offset = ModelQuadUtil.vertexOffset(i);
            // toVanilla copies the color as is, but it is ARGB in FRAPI and ABGR in the vertex format
            vertices[offset + ModelQuadUtil.COLOR_INDEX] = swapRedBlue(vertices[offset + ModelQuadUtil.COLOR_INDEX]);
            if (emissive) {
                vertices[offset + ModelQuadUtil.LIGHT_INDEX] = LightTexture.FULL_BRIGHT;
            }
        }

        // QuadView.toBakedQuad ignores all of these material properties
        int colorIndex = MaterialReader.flag(reader.disableColorIndex, material) ? -1 : quad.colorIndex();
        boolean shade = !MaterialReader.flag(reader.disableDiffuse, material);
        boolean ambientOcclusion = !MaterialReader.flag(reader.disableAo, material);

        this.addQuad(this.layerIndex(reader.blendMode(material)), quad.cullFace(),
                new BakedQuad(vertices, colorIndex, quad.lightFace(), findSprite(quad), shade, ambientOcclusion));
    }

    /** Converts a color between ARGB and ABGR */
    private static int swapRedBlue(int color) {
        return (color & 0xFF00FF00) | ((color >> 16) & 0xFF) | ((color & 0xFF) << 16);
    }

    private void addQuad(int layer, Direction cullFace, BakedQuad quad) {
        if (layer < 0) {
            return;
        }
        this.quads[layer][cullFace == null ? 6 : cullFace.ordinal()].add(quad);
    }

    private static TextureAtlasSprite findSprite(QuadView quad) {
        float u = 0, v = 0;
        for (int i = 0; i < 4; i++) {
            u += quad.spriteU(i, 0);
            v += quad.spriteV(i, 0);
        }
        TextureAtlasSprite sprite = SpriteFinderCache.forBlockAtlas().findNearestSprite(u / 4, v / 4);
        if (sprite == null) {
            sprite = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(MissingTextureAtlasSprite.getLocation());
        }
        return sprite;
    }

    @Override
    public Consumer<Mesh> meshConsumer() {
        return this.meshConsumer;
    }

    @Override
    public BakedModelConsumer bakedModelConsumer() {
        return this.fallbackConsumer;
    }

    @Override
    public Consumer<BakedModel> fallbackConsumer() {
        return this.fallbackConsumer;
    }

    @Override
    public QuadEmitter getEmitter() {
        this.clearQuad();
        return this.emitter;
    }

    @Override
    public void pushTransform(QuadTransform transform) {
        if (transform == null) {
            throw new NullPointerException("Renderer received null QuadTransform.");
        }
        this.transforms.push(transform);
    }

    @Override
    public void popTransform() {
        this.transforms.pop();
    }

    private class FallbackConsumer implements RenderContext.BakedModelConsumer {
        private static final Direction[] FACES_WITH_NULL = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};

        @Override
        public void accept(BakedModel model) {
            this.accept(model, FRAPIQuadCollector.this.state);
        }

        @Override
        public void accept(BakedModel model, BlockState state) {
            FRAPIQuadCollector self = FRAPIQuadCollector.this;
            int defaultLayer = LAYERS.indexOf(self.defaultLayer);
            boolean hasTransforms = !self.transforms.isEmpty();

            for (Direction face : FACES_WITH_NULL) {
                List<BakedQuad> modelQuads = model.getQuads(state, face, self.randomSupplier.get(), self.modelData, self.defaultLayer);

                if (modelQuads.isEmpty()) {
                    continue;
                }

                if (!hasTransforms) {
                    for (BakedQuad quad : modelQuads) {
                        self.addQuad(defaultLayer, face, quad);
                    }
                } else {
                    for (BakedQuad quad : modelQuads) {
                        self.clearQuad();
                        self.target.fromVanilla(quad, self.vanillaMaterial(quad), face);
                        // fromVanilla copies the color as is, but transforms expect ARGB
                        for (int i = 0; i < 4; i++) {
                            self.target.spriteColor(i, 0, swapRedBlue(self.target.spriteColor(i, 0)));
                        }
                        self.emitQuad();
                    }
                }
            }
        }
    }
}
