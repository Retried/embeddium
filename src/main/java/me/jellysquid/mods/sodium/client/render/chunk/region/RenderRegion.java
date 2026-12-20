package me.jellysquid.mods.sodium.client.render.chunk.region;

import it.unimi.dsi.fastutil.objects.Reference2ReferenceOpenHashMap;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.client.gl.arena.GlBufferArena;
import me.jellysquid.mods.sodium.client.gl.arena.SparseBufferPages;
import me.jellysquid.mods.sodium.client.gl.arena.staging.StagingBuffer;
import me.jellysquid.mods.sodium.client.gl.buffer.GlBuffer;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.gl.device.RenderDevice;
import me.jellysquid.mods.sodium.client.gl.tessellation.GlTessellation;
import me.jellysquid.mods.sodium.client.gui.SodiumGameOptions;
import me.jellysquid.mods.sodium.client.render.SodiumWorldRenderer;
import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import me.jellysquid.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import me.jellysquid.mods.sodium.client.util.MathUtil;
import net.minecraft.core.SectionPos;
import org.apache.commons.lang3.Validate;

import java.util.Arrays;
import java.util.Map;

public class RenderRegion {
    public static final int REGION_WIDTH = 8;
    public static final int REGION_HEIGHT = 4;
    public static final int REGION_LENGTH = 8;

    private static final int REGION_WIDTH_M = RenderRegion.REGION_WIDTH - 1;
    private static final int REGION_HEIGHT_M = RenderRegion.REGION_HEIGHT - 1;
    private static final int REGION_LENGTH_M = RenderRegion.REGION_LENGTH - 1;

    protected static final int REGION_WIDTH_SH = Integer.bitCount(REGION_WIDTH_M);
    protected static final int REGION_HEIGHT_SH = Integer.bitCount(REGION_HEIGHT_M);
    protected static final int REGION_LENGTH_SH = Integer.bitCount(REGION_LENGTH_M);

    public static final int REGION_SIZE = REGION_WIDTH * REGION_HEIGHT * REGION_LENGTH;

    static {
        Validate.isTrue(MathUtil.isPowerOfTwo(REGION_WIDTH));
        Validate.isTrue(MathUtil.isPowerOfTwo(REGION_HEIGHT));
        Validate.isTrue(MathUtil.isPowerOfTwo(REGION_LENGTH));
    }

    private final StagingBuffer stagingBuffer;
    private final int x, y, z;

    private final ChunkRenderList renderList;

    private final RenderSection[] sections = new RenderSection[RenderRegion.REGION_SIZE];
    private int sectionCount;

    // Embeddium: chunk fade-in. Start time (System.nanoTime, 0 = not fading) and progress of each section.
    private final long[] fadeStart = new long[REGION_SIZE];
    private final float[] sectionFade = new float[REGION_SIZE];
    private int fadingSections;

    // Embeddium: sections hidden by the GPU occlusion culler (one bit per section, see GpuOcclusionCuller)
    private final long[] gpuOccluded = new long[REGION_SIZE / 64];

    // Embeddium: GPU-driven occlusion culling. A stable slot in the culler's visibility buffer, and the frame in which
    // each section was last tested (0 = never), see GpuOcclusionCuller.
    private final int gpuSlot = GpuSlotAllocator.allocate();
    private final int[] gpuTestFrame = new int[REGION_SIZE];
    private boolean gpuSlotFreed;

    private final Map<TerrainRenderPass, SectionRenderDataStorage> sectionRenderData = new Reference2ReferenceOpenHashMap<>();
    private DeviceResources resources;

    public RenderRegion(int x, int y, int z, StagingBuffer stagingBuffer) {
        Arrays.fill(this.sectionFade, 1.0f);
        this.x = x;
        this.y = y;
        this.z = z;

        this.stagingBuffer = stagingBuffer;
        this.renderList = new ChunkRenderList(this);
    }

    public static long key(int x, int y, int z) {
        return SectionPos.asLong(x, y, z);
    }

    public int getChunkX() {
        return this.x << REGION_WIDTH_SH;
    }

    public int getChunkY() {
        return this.y << REGION_HEIGHT_SH;
    }

    public int getChunkZ() {
        return this.z << REGION_LENGTH_SH;
    }

    public int getOriginX() {
        return this.getChunkX() << 4;
    }

    public int getOriginY() {
        return this.getChunkY() << 4;
    }

    public int getOriginZ() {
        return this.getChunkZ() << 4;
    }

    public int getCenterX() {
        return (this.getChunkX() + REGION_WIDTH / 2) << 4;
    }

    public int getCenterY() {
        return (this.getChunkY() + REGION_HEIGHT / 2) << 4;
    }

    public int getCenterZ() {
        return (this.getChunkZ() + REGION_LENGTH / 2) << 4;
    }

    public void delete(CommandList commandList) {
        for (var storage : this.sectionRenderData.values()) {
            storage.delete();
        }

        this.sectionRenderData.clear();

        if (this.resources != null) {
            this.resources.delete(commandList);
            this.resources = null;
        }

        Arrays.fill(this.sections, null);

        if (!this.gpuSlotFreed) {
            this.gpuSlotFreed = true;
            GpuSlotAllocator.free(this.gpuSlot);
        }
    }

    public boolean isEmpty() {
        return this.sectionCount == 0;
    }

    public SectionRenderDataStorage getStorage(TerrainRenderPass pass) {
        return this.sectionRenderData.get(pass);
    }

    public SectionRenderDataStorage createStorage(TerrainRenderPass pass) {
        var storage = this.sectionRenderData.get(pass);

        if (storage == null) {
            this.sectionRenderData.put(pass, storage = new SectionRenderDataStorage());
        }

        return storage;
    }

    public void refresh(CommandList commandList) {
        if (this.resources != null) {
            this.resources.deleteTessellations(commandList);
        }

        for (var storage : this.sectionRenderData.values()) {
            storage.onBufferResized();
        }
    }

    public void addSection(RenderSection section) {
        var sectionIndex = section.getSectionIndex();
        var prev = this.sections[sectionIndex];

        if (prev != null) {
            throw new IllegalStateException("Section has already been added to the region");
        }

        this.sections[sectionIndex] = section;
        this.sectionCount++;
    }

    public void removeSection(RenderSection section) {
        var sectionIndex = section.getSectionIndex();
        var prev = this.sections[sectionIndex];

        if (prev == null) {
            throw new IllegalStateException("Section was not loaded within the region");
        } else if (prev != section) {
            throw new IllegalStateException("Tried to remove the wrong section");
        }

        for (var storage : this.sectionRenderData.values()) {
            storage.removeMeshes(sectionIndex);
        }

        this.sections[sectionIndex] = null;
        this.sectionCount--;
        this.clearFade(sectionIndex);
        this.gpuOccluded[sectionIndex >> 6] &= ~(1L << sectionIndex);
    }

    /**
     * Embeddium: whether the GPU occlusion culler found the section hidden behind drawn terrain.
     */
    public boolean isGpuOccluded(int sectionIndex) {
        return (this.gpuOccluded[sectionIndex >> 6] & (1L << sectionIndex)) != 0L;
    }

    public void setGpuOccluded(int sectionIndex) {
        this.gpuOccluded[sectionIndex >> 6] |= (1L << sectionIndex);
    }

    /**
     * Embeddium: the index of the section's entry in the GPU-driven occlusion culler's visibility buffer.
     */
    public int getGpuVisibilityIndex(int sectionIndex) {
        return (this.gpuSlot * REGION_SIZE) + sectionIndex;
    }

    public int getGpuTestFrame(int sectionIndex) {
        return this.gpuTestFrame[sectionIndex];
    }

    public void setGpuTestFrame(int sectionIndex, int frame) {
        this.gpuTestFrame[sectionIndex] = frame;
    }

    public void clearGpuOcclusion() {
        Arrays.fill(this.gpuOccluded, 0L);
    }

    /**
     * Embeddium: starts the fade-in of a section that was just built for the first time.
     */
    public void startFade(int sectionIndex, long now) {
        if (this.fadeStart[sectionIndex] == 0L) {
            this.fadingSections++;
        }

        this.fadeStart[sectionIndex] = now;
        this.sectionFade[sectionIndex] = 0.0f;
    }

    private void clearFade(int sectionIndex) {
        if (this.fadeStart[sectionIndex] != 0L) {
            this.fadeStart[sectionIndex] = 0L;
            this.fadingSections--;
        }

        this.sectionFade[sectionIndex] = 1.0f;
    }

    /**
     * Embeddium: moves every fading section of this region on to the given time.
     */
    public void updateFade(long now, SodiumGameOptions.ChunkFadeInQuality quality) {
        if (this.fadingSections == 0) {
            return;
        }

        for (int i = 0; i < REGION_SIZE; i++) {
            long start = this.fadeStart[i];

            if (start == 0L) {
                continue;
            }

            float progress = quality.progress(now - start);

            if (progress >= 1.0f) {
                this.clearFade(i);
            } else {
                this.sectionFade[i] = progress;
            }
        }
    }

    public boolean hasFadingSections() {
        return this.fadingSections != 0;
    }

    /**
     * How far each section has faded in (0 to 1), by local section index.
     */
    public float[] getSectionFade() {
        return this.sectionFade;
    }

    public RenderSection getSection(int id) {
        return this.sections[id];
    }

    public DeviceResources getResources() {
        return this.resources;
    }

    public DeviceResources createResources(CommandList commandList) {
        if (this.resources == null) {
            this.resources = new DeviceResources(commandList, this.stagingBuffer);
        }

        return this.resources;
    }

    public void update(CommandList commandList) {
        if (this.resources != null) {
            this.resources.update(commandList);
        }

        if (this.resources != null && this.resources.shouldDelete()) {
            this.resources.delete(commandList);
            this.resources = null;
        }
    }

    public ChunkRenderList getRenderList() {
        return this.renderList;
    }

    public static class DeviceResources {
        private final GlBufferArena geometryArena;
        private final GlBufferArena indexArena;
        private GlTessellation tessellation;
        private GlTessellation indexedTessellation;

        public DeviceResources(CommandList commandList, StagingBuffer stagingBuffer) {
            int stride;
            if(!SodiumClientMod.canUseVanillaVertices()) {
                // this line must be left unchanged for the Oculus mixin to apply
                stride = ChunkMeshFormats.COMPACT.getVertexFormat().getStride();
            } else {
                stride = ChunkMeshFormats.VANILLA_LIKE.getVertexFormat().getStride();
            }
            boolean sparse = useSparseBuffers();
            this.geometryArena = new GlBufferArena(commandList, REGION_SIZE * 756, stride, stagingBuffer, sparse);
            this.indexArena = new GlBufferArena(commandList, (REGION_SIZE * 378) / 4 * 6, 4, stagingBuffer, sparse);
        }

        private static boolean useSparseBuffers() {
            return SodiumClientMod.options().advanced.useSparseBuffers && SparseBufferPages.isSupported(RenderDevice.INSTANCE);
        }

        public void update(CommandList commandList) {
            this.geometryArena.update(commandList);
            this.indexArena.update(commandList);
        }

        public void updateTessellation(CommandList commandList, GlTessellation tessellation) {
            if (this.tessellation != null) {
                this.tessellation.delete(commandList);
            }

            this.tessellation = tessellation;
        }

        public GlTessellation getTessellation() {
            return this.tessellation;
        }

        public void updateIndexedTessellation(CommandList commandList, GlTessellation tessellation) {
            if (this.indexedTessellation != null) {
                this.indexedTessellation.delete(commandList);
            }

            this.indexedTessellation = tessellation;
        }

        public GlTessellation getIndexedTessellation() {
            return this.indexedTessellation;
        }

        public void deleteTessellations(CommandList commandList) {
            if (this.tessellation != null) {
                this.tessellation.delete(commandList);
                this.tessellation = null;
            }

            if (this.indexedTessellation != null) {
                this.indexedTessellation.delete(commandList);
                this.indexedTessellation = null;
            }
        }

        public GlBuffer getVertexBuffer() {
            return this.geometryArena.getBufferObject();
        }

        public GlBuffer getIndexBuffer() {
            return this.indexArena.getBufferObject();
        }

        public void delete(CommandList commandList) {
            this.deleteTessellations(commandList);
            this.geometryArena.delete(commandList);
            this.indexArena.delete(commandList);
        }

        public GlBufferArena getGeometryArena() {
            return this.geometryArena;
        }

        public GlBufferArena getIndexArena() {
            return this.indexArena;
        }


        public boolean shouldDelete() {
            return this.geometryArena.isEmpty();
        }
    }
}
