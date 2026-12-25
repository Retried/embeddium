package me.jellysquid.mods.sodium.client.render.chunk;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMaps;
import it.unimi.dsi.fastutil.longs.Long2ReferenceOpenHashMap;
import it.unimi.dsi.fastutil.objects.*;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.client.gui.SodiumGameOptions;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.gl.device.RenderDevice;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import me.jellysquid.mods.sodium.client.render.chunk.compile.executor.ChunkBuilder;
import me.jellysquid.mods.sodium.client.render.chunk.compile.executor.ChunkJobResult;
import me.jellysquid.mods.sodium.client.render.chunk.compile.executor.ChunkJobCollector;
import me.jellysquid.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask;
import me.jellysquid.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderSortTask;
import me.jellysquid.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderTask;
import me.jellysquid.mods.sodium.client.render.chunk.data.BuiltSectionInfo;
import me.jellysquid.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts;
import me.jellysquid.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import me.jellysquid.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import me.jellysquid.mods.sodium.client.render.chunk.lists.VisibleChunkCollector;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.AsyncOcclusionCuller;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.GpuOcclusionCuller;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.GraphDirection;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegionManager;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import me.jellysquid.mods.sodium.client.render.texture.SpriteUtil;
import me.jellysquid.mods.sodium.client.render.viewport.CameraTransform;
import me.jellysquid.mods.sodium.client.render.viewport.Viewport;
import me.jellysquid.mods.sodium.client.util.MathUtil;
import me.jellysquid.mods.sodium.client.util.iterator.ByteIterator;
import me.jellysquid.mods.sodium.client.world.WorldSlice;
import me.jellysquid.mods.sodium.client.world.cloned.ChunkRenderContext;
import me.jellysquid.mods.sodium.client.world.cloned.ClonedChunkSectionCache;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.ArrayUtils;
import org.embeddedt.embeddium.api.ChunkMeshEvent;
import org.embeddedt.embeddium.render.ShaderModBridge;
import org.embeddedt.embeddium.render.chunk.sorting.TranslucentQuadAnalyzer;
import org.embeddedt.embeddium.util.sodium.FlawlessFrames;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedDeque;

public class RenderSectionManager {
    private final ChunkBuilder builder;

    private final Thread renderThread = Thread.currentThread();

    private final RenderRegionManager regions;
    private final ClonedChunkSectionCache sectionCache;

    private final Long2ReferenceMap<RenderSection> sectionByPosition = new Long2ReferenceOpenHashMap<>();

    /**
     * Embeddium: guards changes of {@link #sectionByPosition}, so the asynchronous occlusion culler can look sections up
     * from its own thread. The render thread is the only writer, so its own reads need no lock.
     */
    private final Object sectionByPositionLock = new Object();

    private final ConcurrentLinkedDeque<ChunkJobResult<ChunkBuildOutput>> buildResults = new ConcurrentLinkedDeque<>();
    private final ConcurrentLinkedDeque<Runnable> asyncSubmittedTasks = new ConcurrentLinkedDeque<>();

    private final ChunkRenderer chunkRenderer;

    private final ClientLevel world;

    private final ReferenceSet<RenderSection> sectionsWithGlobalEntities = new ReferenceOpenHashSet<>();

    private final OcclusionCuller occlusionCuller;

    // Embeddium: null unless the "async occlusion culling" option was on when this renderer was created
    // (created and shut down when the option changes, so changing it needs no renderer reload)
    private @Nullable AsyncOcclusionCuller asyncOcclusionCuller;

    // Embeddium: null unless the "GPU occlusion culling" option is on (and supported). Created and deleted when the
    // option changes, so changing it needs no renderer reload.
    private @Nullable GpuOcclusionCuller gpuOcclusionCuller;
    private boolean gpuOcclusionCullerFailed;

    // Embeddium: the render frame of the last async result taken into the render lists
    private int lastReplayedFrame = -1;

    private final int renderDistance;

    private final ChunkVertexType vertexType;

    @NotNull
    private SortedRenderLists renderLists;

    @NotNull
    private Map<ChunkUpdateType, ArrayDeque<RenderSection>> rebuildLists;

    private int lastUpdatedFrame;

    private boolean needsUpdate;

    private @Nullable BlockPos lastCameraPosition;
    private Vec3 cameraPosition = Vec3.ZERO;

    private final boolean translucencySorting;

    /**
     * Important updates submitted during the last frame in the "Defer One Frame" mode, which the next frame waits for.
     */
    private ChunkJobCollector previousFrameImportantRebuilds;

    // Embeddium: when chunk updates were last scheduled, to know how long a frame takes
    private long lastChunkUpdateTime;

    // Embeddium: chunk fade-in (fixed for the renderer's life: changing the option reloads the renderer)
    private final SodiumGameOptions.ChunkFadeInQuality chunkFadeIn = SodiumClientMod.options().quality.chunkFadeInQuality;

    public RenderSectionManager(ClientLevel world, int renderDistance, CommandList commandList) {
        ChunkVertexType vertexType = SodiumClientMod.canUseVanillaVertices() ? ChunkMeshFormats.VANILLA_LIKE : ChunkMeshFormats.COMPACT;

        this.chunkRenderer = new DefaultChunkRenderer(RenderDevice.INSTANCE, vertexType);

        this.vertexType = vertexType;

        this.world = world;
        this.builder = new ChunkBuilder(world, vertexType);

        this.needsUpdate = true;
        this.renderDistance = renderDistance;

        this.regions = new RenderRegionManager(commandList);
        this.sectionCache = new ClonedChunkSectionCache(this.world);

        this.renderLists = SortedRenderLists.empty();
        this.occlusionCuller = new OcclusionCuller(Long2ReferenceMaps.unmodifiable(this.sectionByPosition), this.world);
        this.asyncOcclusionCuller = SodiumClientMod.options().performance.useAsyncOcclusionCulling ? this.createAsyncOcclusionCuller() : null;

        this.rebuildLists = new EnumMap<>(ChunkUpdateType.class);

        for (var type : ChunkUpdateType.values()) {
            this.rebuildLists.put(type, new ArrayDeque<>());
        }

        this.translucencySorting = SodiumClientMod.canApplyTranslucencySorting();
    }

    /**
     * Embeddium: creates or deletes the GPU occlusion culler to follow the option.
     */
    private void updateGpuOcclusionCuller() {
        boolean wanted = SodiumClientMod.options().performance.useGpuOcclusionCulling && !ShaderModBridge.isNvidiumEnabled();

        if (!wanted) {
            this.gpuOcclusionCullerFailed = false;

            if (this.gpuOcclusionCuller != null) {
                this.gpuOcclusionCuller.delete(this.regions.getLoadedRegions());
                this.gpuOcclusionCuller = null;
            }

            return;
        }

        if (this.gpuOcclusionCuller != null || this.gpuOcclusionCullerFailed) {
            return;
        }

        // only try once until the option is turned off and on again
        this.gpuOcclusionCullerFailed = true;

        if (!GpuOcclusionCuller.isSupported()) {
            SodiumClientMod.logger().warn("GPU occlusion culling is enabled, but needs OpenGL 4.3, which this graphics card or driver does not provide");
            return;
        }

        try {
            this.gpuOcclusionCuller = new GpuOcclusionCuller();
            this.gpuOcclusionCullerFailed = false;
        } catch (RuntimeException e) {
            SodiumClientMod.logger().error("Could not set up GPU occlusion culling, it stays off", e);
        }
    }

    /**
     * Embeddium: takes the newest finished GPU occlusion test into the regions. Called once per frame, before terrain
     * is drawn.
     */
    public void beginGpuOcclusionFrame(double cameraX, double cameraY, double cameraZ) {
        this.updateGpuOcclusionCuller();

        if (this.gpuOcclusionCuller != null) {
            this.gpuOcclusionCuller.beginFrame(this.regions.getLoadedRegions(), cameraX, cameraY, cameraZ, canUseGpuOcclusion());
        }
    }

    /**
     * Embeddium: tests the sections in the render lists against the depth buffer. Called after the opaque terrain of
     * the frame was drawn.
     */
    public void runGpuOcclusionTest(ChunkRenderMatrices matrices, double x, double y, double z) {
        if (this.gpuOcclusionCuller != null && canUseGpuOcclusion()) {
            this.gpuOcclusionCuller.runTest(matrices, this.renderLists, x, y, z);
        }
    }

    private static boolean canUseGpuOcclusion() {
        // frames which are recorded (e.g. by a replay mod) must not depend on older frames; shader packs and Nvidium
        // draw terrain (and its depth) their own way
        return !FlawlessFrames.isActive() && !ShaderModBridge.areShadersEnabled() && !ShaderModBridge.isNvidiumEnabled();
    }

    public @Nullable GpuOcclusionCuller getGpuOcclusionCuller() {
        return this.gpuOcclusionCuller;
    }

    public void runAsyncTasks() {
        Runnable task;

        while ((task = this.asyncSubmittedTasks.poll()) != null) {
            task.run();
        }
    }

    public void update(Camera camera, Viewport viewport, int frame, boolean spectator) {
        this.lastCameraPosition = camera.getBlockPosition();
        this.cameraPosition = camera.getPosition();

        this.createTerrainRenderList(camera, viewport, frame, spectator);

        this.needsUpdate = false;
        this.lastUpdatedFrame = frame;
    }

    private void checkTranslucencyChange() {
        if(!this.translucencySorting || lastCameraPosition == null)
            return;

        int camSectionX = SectionPos.blockToSectionCoord(cameraPosition.x);
        int camSectionY = SectionPos.blockToSectionCoord(cameraPosition.y);
        int camSectionZ = SectionPos.blockToSectionCoord(cameraPosition.z);

        this.scheduleTranslucencyUpdates(camSectionX, camSectionY, camSectionZ);
    }

    private void scheduleTranslucencyUpdates(int camSectionX, int camSectionY, int camSectionZ) {
        var sortRebuildList = this.rebuildLists.get(ChunkUpdateType.SORT);
        var importantSortRebuildList = this.rebuildLists.get(ChunkUpdateType.IMPORTANT_SORT);
        var allowImportant = allowImportantRebuilds();
        for (Iterator<ChunkRenderList> it = this.renderLists.iterator(); it.hasNext(); ) {
            ChunkRenderList entry = it.next();
            var region = entry.getRegion();
            ByteIterator sectionIterator = entry.sectionsWithGeometryIterator(false);
            if (sectionIterator == null) {
                continue;
            }
            while (sectionIterator.hasNext()) {
                var section = region.getSection(sectionIterator.nextByteAsInt());

                if (section == null || !section.isBuilt()) {
                    // Nonexistent/unbuilt sections are not relevant
                    continue;
                }

                boolean hasTranslucentData = section.isNeedsDynamicTranslucencySorting();

                if (!hasTranslucentData) {
                    // Sections without sortable translucent data are not relevant
                    continue;
                }

                ChunkUpdateType update = ChunkUpdateType.getPromotionUpdateType(section.getPendingUpdate(), (allowImportant && this.shouldPrioritizeRebuild(section)) ? ChunkUpdateType.IMPORTANT_SORT : ChunkUpdateType.SORT);

                if (update == null) {
                    // We wouldn't be able to resort this section anyway
                    continue;
                }

                double dx = cameraPosition.x - section.lastCameraX;
                double dy = cameraPosition.y - section.lastCameraY;
                double dz = cameraPosition.z - section.lastCameraZ;
                double camDelta = (dx * dx) + (dy * dy) + (dz * dz);

                if (camDelta < 1) {
                    // Didn't move enough, ignore
                    continue;
                }

                boolean cameraChangedSection = camSectionX != SectionPos.blockToSectionCoord(section.lastCameraX) ||
                        camSectionY != SectionPos.blockToSectionCoord(section.lastCameraY) ||
                        camSectionZ != SectionPos.blockToSectionCoord(section.lastCameraZ);

                if (cameraChangedSection || section.isAlignedWithSectionOnGrid(camSectionX, camSectionY, camSectionZ)) {
                    section.setPendingUpdate(update);
                    // Inject it into the rebuild lists
                    (update == ChunkUpdateType.IMPORTANT_SORT ? importantSortRebuildList : sortRebuildList).add(section);

                    section.lastCameraX = cameraPosition.x;
                    section.lastCameraY = cameraPosition.y;
                    section.lastCameraZ = cameraPosition.z;
                }
            }
        }
    }

    private AsyncOcclusionCuller createAsyncOcclusionCuller() {
        return new AsyncOcclusionCuller(Long2ReferenceMaps.unmodifiable(Long2ReferenceMaps.synchronize(this.sectionByPosition, this.sectionByPositionLock)), this.world);
    }

    private boolean asyncOcclusionCullerOutdated() {
        return SodiumClientMod.options().performance.useAsyncOcclusionCulling != (this.asyncOcclusionCuller != null);
    }

    /**
     * Embeddium: starts or stops the asynchronous occlusion culler to follow the option. The cull thread only writes the
     * per-search scratch state of sections, so switching between the two paths only needs a new search.
     */
    private void updateAsyncOcclusionCuller() {
        if (!this.asyncOcclusionCullerOutdated()) {
            return;
        }

        if (this.asyncOcclusionCuller != null) {
            this.asyncOcclusionCuller.shutdown();
            this.asyncOcclusionCuller = null;
        } else {
            this.asyncOcclusionCuller = this.createAsyncOcclusionCuller();
        }

        this.needsUpdate = true;
    }

    private void createTerrainRenderList(Camera camera, Viewport viewport, int frame, boolean spectator) {
        this.updateAsyncOcclusionCuller();

        if (this.asyncOcclusionCuller != null) {
            this.createTerrainRenderListAsync(this.asyncOcclusionCuller, camera, viewport, frame, spectator);
            return;
        }

        this.resetRenderLists();

        final var searchDistance = this.getSearchDistance();
        final var useOcclusionCulling = this.shouldUseOcclusionCulling(camera, spectator);

        var visitor = new VisibleChunkCollector(frame);

        long visibilityStart = System.nanoTime();
        this.occlusionCuller.findVisible(visitor, viewport, searchDistance, useOcclusionCulling, frame);
        this.recordVisibilityPass(System.nanoTime() - visibilityStart);

        this.renderLists = visitor.createRenderLists();
        this.rebuildLists = visitor.getRebuildLists();

        this.checkTranslucencyChange();
    }

    /**
     * Embeddium: asynchronous occlusion culling (idea from Nvidium's AsyncOcclusionTracker). When the graph changed, a
     * new search is handed to the cull thread; the newest finished search, if there is one, is then replayed into the
     * render lists and rebuild queues here on the render thread. Until a search finishes, the previous lists stay.
     */
    private void createTerrainRenderListAsync(AsyncOcclusionCuller culler, Camera camera, Viewport viewport, int frame, boolean spectator) {
        AsyncOcclusionCuller.Result result = null;

        if (this.needsUpdate) {
            var request = new AsyncOcclusionCuller.Request(viewport.widened(AsyncOcclusionCuller.FRUSTUM_WIDENING),
                    this.getSearchDistance(), this.shouldUseOcclusionCulling(camera, spectator));

            if (FlawlessFrames.isActive()) {
                // frames which are recorded (e.g. by a replay mod) must show exactly the current camera
                result = culler.searchNow(request);
            } else {
                culler.submit(request);
            }
        }

        if (result == null) {
            result = culler.poll();
        }

        if (result == null) {
            return;
        }

        try {
            this.replayVisibleSections(result, viewport, frame);
        } finally {
            culler.recycle(result);
        }
    }

    private void replayVisibleSections(AsyncOcclusionCuller.Result result, Viewport viewport, int frame) {
        long start = System.nanoTime();

        var visitor = new VisibleChunkCollector(frame);

        for (int i = 0, size = result.size(); i < size; i++) {
            RenderSection section = result.getSection(i);

            if (section.isDisposed()) {
                // unloaded after the search reached it
                continue;
            }

            section.setLastReplayedFrame(frame);

            // The search used a widened frustum, so drop what the current camera does not see
            boolean visible = result.isVisible(i) && OcclusionCuller.isWithinFrustum(viewport, section);

            visitor.visit(section, visible);
        }

        this.renderLists = visitor.createRenderLists();
        this.rebuildLists = visitor.getRebuildLists();
        this.lastReplayedFrame = frame;

        this.recordVisibilityPass(result.getSearchNanos());
        this.lastReplayNanos = System.nanoTime() - start;

        this.checkTranslucencyChange();
    }

    private long lastReplayNanos;

    // Debug statistics for F3 (idea from Nvidium's statistics): how long the visibility search takes
    private long lastVisibilityPassNanos;
    private double averageVisibilityPassNanos;

    private void recordVisibilityPass(long nanos) {
        this.lastVisibilityPassNanos = nanos;
        // exponential moving average over roughly the last 50 passes, so the F3 value is readable
        this.averageVisibilityPassNanos = this.averageVisibilityPassNanos == 0 ? nanos : this.averageVisibilityPassNanos * 0.98 + nanos * 0.02;
    }

    private float getSearchDistance() {
        float distance;

        // TODO: does *every* shaderpack really disable fog?
        if (SodiumClientMod.options().performance.useFogOcclusion && !ShaderModBridge.areShadersEnabled()) {
            distance = this.getEffectiveRenderDistance();
        } else {
            distance = this.getRenderDistance();
        }

        return distance;
    }

    private boolean shouldUseOcclusionCulling(Camera camera, boolean spectator) {
        final boolean useOcclusionCulling;
        BlockPos origin = camera.getBlockPosition();

        if (spectator && this.world.getBlockState(origin)
                .isSolidRender(this.world, origin))
        {
            useOcclusionCulling = false;
        } else {
            useOcclusionCulling = Minecraft.getInstance().smartCull;
        }
        return useOcclusionCulling;
    }

    private void resetRenderLists() {
        this.renderLists = SortedRenderLists.empty();

        for (var list : this.rebuildLists.values()) {
            list.clear();
        }
    }

    public void onSectionAdded(int x, int y, int z) {
        long key = SectionPos.asLong(x, y, z);

        if (this.sectionByPosition.containsKey(key)) {
            return;
        }

        RenderRegion region = this.regions.createForChunk(x, y, z);

        RenderSection renderSection = new RenderSection(region, x, y, z);
        region.addSection(renderSection);

        synchronized (this.sectionByPositionLock) {
            this.sectionByPosition.put(key, renderSection);
        }

        ChunkAccess chunk = this.world.getChunk(x, z);
        LevelChunkSection section = chunk.getSections()[this.world.getSectionIndexFromSectionY(y)];

        boolean isEmpty = (section == null || section.hasOnlyAir()) && ChunkMeshEvent.post(this.world, SectionPos.of(x, y, z)).isEmpty();
        if (isEmpty) {
            this.updateSectionInfo(renderSection, BuiltSectionInfo.EMPTY);
        } else {
            renderSection.setPendingUpdate(ChunkUpdateType.INITIAL_BUILD);
        }

        this.connectNeighborNodes(renderSection);

        this.needsUpdate = true;
    }

    public void onSectionRemoved(int x, int y, int z) {
        RenderSection section;

        synchronized (this.sectionByPositionLock) {
            section = this.sectionByPosition.remove(SectionPos.asLong(x, y, z));
        }

        if (section == null) {
            return;
        }

        RenderRegion region = section.getRegion();

        if (region != null) {
            region.removeSection(section);
        }

        this.disconnectNeighborNodes(section);
        this.updateSectionInfo(section, null);

        section.delete();

        this.needsUpdate = true;
    }

    public void renderLayer(ChunkRenderMatrices matrices, TerrainRenderPass pass, double x, double y, double z) {
        RenderDevice device = RenderDevice.INSTANCE;
        CommandList commandList = device.createCommandList();

        if (this.chunkRenderer instanceof DefaultChunkRenderer defaultRenderer) {
            // Embeddium: hide the draws of sections that the GPU found occluded, without reading the result back
            var culler = this.gpuOcclusionCuller;
            defaultRenderer.setGpuOcclusionCuller(culler != null && culler.getMode() == GpuOcclusionCuller.Mode.GPU_DRIVEN &&
                    canUseGpuOcclusion() ? culler : null);
        }

        this.chunkRenderer.render(matrices, commandList, this.renderLists, pass, new CameraTransform(x, y, z));

        commandList.flush();
    }

    public void tickVisibleRenders() {
        Iterator<ChunkRenderList> it = this.renderLists.iterator();

        while (it.hasNext()) {
            ChunkRenderList renderList = it.next();

            var region = renderList.getRegion();
            var iterator = renderList.sectionsWithSpritesIterator();

            if (iterator == null) {
                continue;
            }

            while (iterator.hasNext()) {
                var section = region.getSection(iterator.nextByteAsInt());

                if (section == null) {
                    continue;
                }

                var sprites = section.getAnimatedSprites();

                if (sprites == null) {
                    continue;
                }

                for (TextureAtlasSprite sprite : sprites) {
                    SpriteUtil.markSpriteActive(sprite);
                }
            }
        }
    }

    public boolean isSectionVisible(int x, int y, int z) {
        RenderSection render = this.getRenderSection(x, y, z);

        if (render == null) {
            return false;
        }

        if (this.asyncOcclusionCuller != null) {
            // the cull thread owns getLastVisibleFrame() then, so use what the render lists were last built from
            return render.getLastReplayedFrame() == this.lastReplayedFrame;
        }

        return render.getLastVisibleFrame() == this.lastUpdatedFrame;
    }

    public void updateChunks(boolean updateImmediately) {
        long updateTime = System.nanoTime();
        // 0 for the first frame, which gives the smallest budget
        long frameNanos = this.lastChunkUpdateTime == 0 ? 0 : updateTime - this.lastChunkUpdateTime;
        this.lastChunkUpdateTime = updateTime;

        this.sectionCache.cleanup();
        this.regions.update();

        // "Defer One Frame": the important updates scheduled during the last frame must be done now, so that
        // uploadChunks() shows them in this frame
        if (this.previousFrameImportantRebuilds != null) {
            this.previousFrameImportantRebuilds.awaitCompletionOrCancellation(this.builder);
            this.previousFrameImportantRebuilds = null;
        }

        var blockingRebuilds = new ChunkJobCollector(Integer.MAX_VALUE, this.buildResults::add);
        var deferredRebuilds = new ChunkJobCollector(this.builder.getSchedulingBudget(frameNanos), this.buildResults::add);

        if (!updateImmediately && SodiumClientMod.options().performance.getChunkUpdateMode() == SodiumGameOptions.ChunkUpdateMode.DEFER_ONE_FRAME) {
            var importantRebuilds = new ChunkJobCollector(Integer.MAX_VALUE, this.buildResults::add);

            this.submitRebuildTasks(importantRebuilds, ChunkUpdateType.IMPORTANT_REBUILD);
            this.submitRebuildTasks(importantRebuilds, ChunkUpdateType.IMPORTANT_SORT);

            if (!importantRebuilds.isEmpty()) {
                this.previousFrameImportantRebuilds = importantRebuilds;
            }
        } else {
            this.submitRebuildTasks(blockingRebuilds, ChunkUpdateType.IMPORTANT_REBUILD);
            this.submitRebuildTasks(blockingRebuilds, ChunkUpdateType.IMPORTANT_SORT);
        }
        this.submitRebuildTasks(updateImmediately ? blockingRebuilds : deferredRebuilds, ChunkUpdateType.REBUILD);
        this.submitRebuildTasks(updateImmediately ? blockingRebuilds : deferredRebuilds, ChunkUpdateType.INITIAL_BUILD);

        var deferredSorts = new ChunkJobCollector(this.builder.getSortSchedulingBudget(), this.buildResults::add);
        this.submitRebuildTasks(updateImmediately ? blockingRebuilds : deferredSorts, ChunkUpdateType.SORT);

        blockingRebuilds.awaitCompletion(this.builder);

        if (this.chunkFadeIn.isEnabled()) {
            long now = System.nanoTime();

            for (var region : this.regions.getLoadedRegions()) {
                region.updateFade(now, this.chunkFadeIn);
            }
        }
    }

    public void uploadChunks() {
        var results = this.collectChunkBuildResults();

        if (results.isEmpty()) {
            return;
        }

        this.processChunkBuildResults(results);

        for (var result : results) {
            result.delete();
        }

        this.needsUpdate = true;
    }

    private void processChunkBuildResults(ArrayList<ChunkBuildOutput> results) {
        var filtered = filterChunkBuildResults(results);

        this.regions.uploadMeshes(RenderDevice.INSTANCE.createCommandList(), filtered);

        long now = System.nanoTime();

        for (var result : filtered) {
            if(result.info != null) {
                // Embeddium: a section's first mesh fades in; later rebuilds (block changes) do not
                if (this.chunkFadeIn.isEnabled() && !result.render.isBuilt()) {
                    result.render.getRegion().startFade(result.render.getSectionIndex(), now);
                }

                this.updateSectionInfo(result.render, result.info);
                if (this.translucencySorting) {
                    // We only change the translucency info on full rebuilds, as sorts can keep using the same data
                    this.updateTranslucencyInfo(result.render, result.meshes);
                }
            }

            var job = result.render.getBuildCancellationToken();

            if (job != null && result.buildTime >= result.render.getLastSubmittedFrame()) {
                result.render.setBuildCancellationToken(null);
            }

            result.render.setLastBuiltFrame(result.buildTime);
        }
    }

    private void updateTranslucencyInfo(RenderSection render, Map<TerrainRenderPass, BuiltSectionMeshParts> meshes) {
        Map<TerrainRenderPass, TranslucentQuadAnalyzer.SortState> sortStates = new Reference2ObjectArrayMap<>();
        for(var entry : meshes.entrySet()) {
            if(entry.getKey().isSorted()) {
                sortStates.put(entry.getKey(), entry.getValue().getSortState().compactForStorage());
            }
        }
        render.setTranslucencySortStates(sortStates.isEmpty() ? Collections.emptyMap() : sortStates);
    }

    private void updateSectionInfo(RenderSection render, BuiltSectionInfo info) {
        render.setInfo(info);

        if (info == null || ArrayUtils.isEmpty(info.globalBlockEntities)) {
            this.sectionsWithGlobalEntities.remove(render);
        } else {
            this.sectionsWithGlobalEntities.add(render);
        }
    }

    private static List<ChunkBuildOutput> filterChunkBuildResults(ArrayList<ChunkBuildOutput> outputs) {
        var map = new Reference2ReferenceLinkedOpenHashMap<RenderSection, ChunkBuildOutput>();

        for (var output : outputs) {
            if (output.render.isDisposed() || output.render.getLastBuiltFrame() > output.buildTime) {
                continue;
            }

            var render = output.render;
            var previous = map.get(render);

            if (previous == null || previous.buildTime < output.buildTime) {
                map.put(render, output);
            }
        }

        return new ArrayList<>(map.values());
    }

    private ArrayList<ChunkBuildOutput> collectChunkBuildResults() {
        ArrayList<ChunkBuildOutput> results = new ArrayList<>();
        ChunkJobResult<ChunkBuildOutput> result;

        while ((result = this.buildResults.poll()) != null) {
            results.add(result.unwrap());
        }

        return results;
    }

    private void submitRebuildTasks(ChunkJobCollector collector, ChunkUpdateType type) {
        var queue = this.rebuildLists.get(type);

        while (!queue.isEmpty() && collector.canOffer()) {
            RenderSection section = queue.remove();

            if (section.isDisposed()) {
                continue;
            }

            // Because Sodium creates the update queue on the frame before it's processed,
            // the update type might no longer match. Filter out such a scenario.
            if (section.getPendingUpdate() != type) {
                continue;
            }

            int frame = this.lastUpdatedFrame;
            ChunkBuilderTask<ChunkBuildOutput> task = type.isSort() ? this.createSortTask(section, frame) : this.createRebuildTask(section, frame);

            if (task == null && type.isSort()) {
                // Ignore sorts that became invalid
                section.setPendingUpdate(null);
                continue;
            }

            if (task != null) {
                var job = this.builder.scheduleTask(task, type.isImportant(), collector::onJobFinished);
                collector.addSubmittedJob(job);

                section.setBuildCancellationToken(job);

                if (!type.isSort()) {
                    // Prevent further sorts from being performed on this section
                    section.setTranslucencySortStates(Collections.emptyMap());
                }
            } else {
                var result = ChunkJobResult.successfully(new ChunkBuildOutput(section, BuiltSectionInfo.EMPTY, Collections.emptyMap(), frame));
                this.buildResults.add(result);

                section.setBuildCancellationToken(null);
            }

            section.setLastSubmittedFrame(frame);
            section.setPendingUpdate(null);
        }
    }

    public @Nullable ChunkBuilderMeshingTask createRebuildTask(RenderSection render, int frame) {
        ChunkRenderContext context = WorldSlice.prepare(this.world, render.getPosition(), this.sectionCache);

        if (context == null) {
            return null;
        }

        return new ChunkBuilderMeshingTask(render, context, frame).withCameraPosition(this.cameraPosition);
    }

    public ChunkBuilderSortTask createSortTask(RenderSection render, int frame) {
        Map<TerrainRenderPass, TranslucentQuadAnalyzer.SortState> sortStates = render.getTranslucencySortStates();
        if(sortStates.isEmpty() || sortStates.values().stream().noneMatch(TranslucentQuadAnalyzer.SortState::requiresDynamicSorting))
            return null;
        return new ChunkBuilderSortTask(render, (float)cameraPosition.x, (float)cameraPosition.y, (float)cameraPosition.z, frame, sortStates);
    }

    public void markGraphDirty() {
        this.needsUpdate = true;
    }

    /**
     * Embeddium: 0 if this renderer does not use asynchronous occlusion culling, 1 if it does, 2 if it does and a search
     * failed with an exception.
     */
    public int getAsyncOcclusionCullingState() {
        if (this.asyncOcclusionCuller == null) {
            return 0;
        }

        return this.asyncOcclusionCuller.hasFailed() ? 2 : 1;
    }

    public boolean needsUpdate() {
        // Embeddium: with async culling, keep updating until the cull thread's newest search has been taken
        return this.needsUpdate || this.asyncOcclusionCullerOutdated() || (this.asyncOcclusionCuller != null && this.asyncOcclusionCuller.hasPendingWork());
    }

    public ChunkBuilder getBuilder() {
        return this.builder;
    }

    public void destroy() {
        if (this.asyncOcclusionCuller != null) {
            // stop the cull thread first, it reads the sections that are deleted below
            this.asyncOcclusionCuller.shutdown();
            this.asyncOcclusionCuller = null;
        }

        this.builder.shutdown(); // stop all the workers, and cancel any tasks
        this.previousFrameImportantRebuilds = null;

        if (this.gpuOcclusionCuller != null) {
            this.gpuOcclusionCuller.delete(this.regions.getLoadedRegions());
            this.gpuOcclusionCuller = null;
        }

        for (var result : this.collectChunkBuildResults()) {
            result.delete(); // delete resources for any pending tasks (including those that were cancelled)
        }

        this.sectionsWithGlobalEntities.clear();
        this.resetRenderLists();

        try (CommandList commandList = RenderDevice.INSTANCE.createCommandList()) {
            this.regions.delete(commandList);
            this.chunkRenderer.delete(commandList);
        }
    }

    public int getTotalSections() {
        return this.sectionByPosition.size();
    }

    public int getVisibleChunkCount() {
        var sections = 0;
        var iterator = this.renderLists.iterator();

        while (iterator.hasNext()) {
            var renderList = iterator.next();
            sections += renderList.getSectionsWithGeometryCount();
        }

        return sections;
    }

    private void scheduleRebuildOffThread(int x, int y, int z, boolean important) {
        asyncSubmittedTasks.add(() -> this.scheduleRebuild(x, y, z, important));
    }

    public void scheduleRebuild(int x, int y, int z, boolean important) {
        if (Thread.currentThread() != renderThread) {
            this.scheduleRebuildOffThread(x, y, z, important);
            return;
        }

        this.sectionCache.invalidate(x, y, z);

        RenderSection section = this.sectionByPosition.get(SectionPos.asLong(x, y, z));

        if (section != null) {
            ChunkUpdateType pendingUpdate;

            if (allowImportantRebuilds() && (important || this.shouldPrioritizeRebuild(section))) {
                pendingUpdate = ChunkUpdateType.IMPORTANT_REBUILD;
            } else {
                pendingUpdate = ChunkUpdateType.REBUILD;
            }

            pendingUpdate = ChunkUpdateType.getPromotionUpdateType(section.getPendingUpdate(), pendingUpdate);
            if (pendingUpdate != null) {
                section.setPendingUpdate(pendingUpdate);

                this.needsUpdate = true;
            }
        }
    }

    private static final float NEARBY_REBUILD_DISTANCE = Mth.square(16.0f);

    private boolean shouldPrioritizeRebuild(RenderSection section) {
        return this.lastCameraPosition != null && section.getSquaredDistance(this.lastCameraPosition) < NEARBY_REBUILD_DISTANCE;
    }

    private static boolean allowImportantRebuilds() {
        return SodiumClientMod.options().performance.getChunkUpdateMode().allowsImportantUpdates();
    }

    private float getEffectiveRenderDistance() {
        var color = RenderSystem.getShaderFogColor();
        var distance = RenderSystem.getShaderFogEnd();

        var renderDistance = this.getRenderDistance();

        // The fog must be fully opaque in order to skip rendering of chunks behind it
        if (!Mth.equal(color[3], 1.0f)) {
            return renderDistance;
        }

        return Math.min(renderDistance, distance + 0.5f);
    }

    private float getRenderDistance() {
        return this.renderDistance * 16.0f;
    }

    private void connectNeighborNodes(RenderSection render) {
        for (int direction = 0; direction < GraphDirection.COUNT; direction++) {
            RenderSection adj = this.getRenderSection(render.getChunkX() + GraphDirection.x(direction),
                    render.getChunkY() + GraphDirection.y(direction),
                    render.getChunkZ() + GraphDirection.z(direction));

            if (adj != null) {
                adj.setAdjacentNode(GraphDirection.opposite(direction), render);
                render.setAdjacentNode(direction, adj);
            }
        }
    }

    private void disconnectNeighborNodes(RenderSection render) {
        for (int direction = 0; direction < GraphDirection.COUNT; direction++) {
            RenderSection adj = render.getAdjacent(direction);

            if (adj != null) {
                adj.setAdjacentNode(GraphDirection.opposite(direction), null);
                render.setAdjacentNode(direction, null);
            }
        }
    }

    private RenderSection getRenderSection(int x, int y, int z) {
        return this.sectionByPosition.get(SectionPos.asLong(x, y, z));
    }

    private Collection<String> getSortingStrings() {
        List<String> list = new ArrayList<>();

        int[] sectionCounts = new int[TranslucentQuadAnalyzer.Level.VALUES.length];

        for (Iterator<ChunkRenderList> it = this.renderLists.iterator(); it.hasNext(); ) {
            var renderList = it.next();
            var region = renderList.getRegion();
            var listIter = renderList.sectionsWithGeometryIterator(false);
            if(listIter != null) {
                while(listIter.hasNext()) {
                    RenderSection section = region.getSection(listIter.nextByteAsInt());
                    // Do not count sections without translucent data
                    if(section == null || section.getTranslucencySortStates().isEmpty()) {
                        continue;
                    }

                    sectionCounts[section.getHighestSortingLevel().ordinal()]++;
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Sorting: ");
        TranslucentQuadAnalyzer.Level[] values = TranslucentQuadAnalyzer.Level.VALUES;
        for (int i = 0; i < values.length; i++) {
            TranslucentQuadAnalyzer.Level level = values[i];
            sb.append(level.name());
            sb.append('=');
            sb.append(sectionCounts[level.ordinal()]);
            if((i + 1) < values.length) {
                sb.append(", ");
            }
        }

        list.add(sb.toString());

        var cameraEntity = Minecraft.getInstance().getCameraEntity();
        if(cameraEntity != null) {
            var hitResult = cameraEntity.pick(20, 0, false);
            if(hitResult != null && hitResult.getType() == HitResult.Type.BLOCK) {
                var pos = ((BlockHitResult)hitResult).getBlockPos();
                var self = this.getRenderSection(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
                if(self != null && !self.getTranslucencySortStates().isEmpty() && self.getTranslucencySortStates().keySet().stream().anyMatch(TerrainRenderPass::isSorted)) {
                    list.add("Targeted Section: " + self.getHighestSortingLevel().name());
                }
            }
        }

        return list;
    }

    public Collection<String> getDebugStrings() {
        List<String> list = new ArrayList<>();

        int count = 0, indexCount = 0;

        long deviceUsed = 0;
        long deviceAllocated = 0;

        long indexUsed = 0, indexAllocated = 0;

        for (var region : this.regions.getLoadedRegions()) {
            var resources = region.getResources();

            if (resources == null) {
                continue;
            }

            var buffer = resources.getGeometryArena();

            deviceUsed += buffer.getDeviceUsedMemoryL();
            deviceAllocated += buffer.getDeviceAllocatedMemoryL();

            var indexBuffer = resources.getIndexArena();

            if (indexBuffer != null) {
                indexUsed += indexBuffer.getDeviceUsedMemoryL();
                indexAllocated += indexBuffer.getDeviceAllocatedMemoryL();
                indexCount++;
            }

            count++;
        }

        list.add(String.format("Geometry Pool: %d/%d MiB (%d buffers)", MathUtil.toMib(deviceUsed), MathUtil.toMib(deviceAllocated), count));
        if (indexUsed > 0) {
            list.add(String.format("Index Pool: %d/%d MiB (%d buffers)", MathUtil.toMib(indexUsed), MathUtil.toMib(indexAllocated), indexCount));
        }
        list.add(String.format("Transfer Queue: %s", this.regions.getStagingBuffer().toString()));

        int visibleSections = 0, geometrySections = 0, visibleRegions = 0;
        for (Iterator<ChunkRenderList> it = this.renderLists.iterator(); it.hasNext(); ) {
            ChunkRenderList renderList = it.next();
            visibleSections += renderList.size();
            geometrySections += renderList.getSectionsWithGeometryCount();
            visibleRegions++;
        }
        list.add(String.format("Visible: %d sections (%d with geometry) in %d regions", visibleSections, geometrySections, visibleRegions));
        if (this.asyncOcclusionCuller != null) {
            list.add(String.format("Visibility pass: %.2f ms (avg %.2f ms) async, replay %.2f ms", this.lastVisibilityPassNanos / 1_000_000.0, this.averageVisibilityPassNanos / 1_000_000.0, this.lastReplayNanos / 1_000_000.0));
        } else {
            list.add(String.format("Visibility pass: %.2f ms (avg %.2f ms)", this.lastVisibilityPassNanos / 1_000_000.0, this.averageVisibilityPassNanos / 1_000_000.0));
        }

        if (this.gpuOcclusionCuller != null) {
            list.add(canUseGpuOcclusion() ? this.gpuOcclusionCuller.getDebugString() : "GPU Occlusion: paused");
        } else if (SodiumClientMod.options().performance.useGpuOcclusionCulling) {
            list.add(ShaderModBridge.isNvidiumEnabled() ? "GPU Occlusion: off (Nvidium draws terrain)" : "GPU Occlusion: off (not supported, see log)");
        }

        list.add(String.format("Chunk Builder: Permits=%02d | Busy=%02d | Total=%02d",
                this.builder.getScheduledJobCount(), this.builder.getBusyThreadCount(), this.builder.getTotalThreadCount())
        );

        list.add(String.format("Chunk Queues: U=%02d (P0=%03d | P1=%03d | P2=%03d)",
                this.buildResults.size(),
                this.rebuildLists.get(ChunkUpdateType.IMPORTANT_REBUILD).size(),
                this.rebuildLists.get(ChunkUpdateType.REBUILD).size(),
                this.rebuildLists.get(ChunkUpdateType.INITIAL_BUILD).size())
        );

        if(this.translucencySorting) {
            list.addAll(getSortingStrings());
        }

        return list;
    }

    public @NotNull SortedRenderLists getRenderLists() {
        return this.renderLists;
    }

    /**
     * Embeddium: describes the state of one section, for the automated test log when a test area is not built in time.
     */
    public String describeSection(int x, int y, int z) {
        var section = this.getRenderSection(x, y, z);
        if (section == null) {
            var tracker = me.jellysquid.mods.sodium.client.render.chunk.map.ChunkTrackerHolder.get(this.world);
            return "no render section (chunk " + x + "," + z + " ready on client: " + tracker.getReadyChunks().contains(net.minecraft.world.level.ChunkPos.asLong(x, z)) + ")";
        }
        return "built " + section.isBuilt() + ", disposed " + section.isDisposed() + ", pending " + section.getPendingUpdate()
                + ", job " + (section.getBuildCancellationToken() != null) + ", last visible frame " + section.getLastVisibleFrame()
                + ", last replayed frame " + section.getLastReplayedFrame() + ", last updated frame " + this.lastUpdatedFrame
                + ", needs update " + this.needsUpdate + ", async culler " + (this.asyncOcclusionCuller != null)
                + ", gpu culler " + (this.gpuOcclusionCuller != null);
    }

    public boolean isSectionBuilt(int x, int y, int z) {
        var section = this.getRenderSection(x, y, z);
        return section != null && section.isBuilt();
    }

    public void onChunkAdded(int x, int z) {
        for (int y = this.world.getMinSection(); y < this.world.getMaxSection(); y++) {
            this.onSectionAdded(x, y, z);
        }
    }

    public void onChunkRemoved(int x, int z) {
        for (int y = this.world.getMinSection(); y < this.world.getMaxSection(); y++) {
            this.onSectionRemoved(x, y, z);
        }
    }

    public Collection<RenderSection> getSectionsWithGlobalEntities() {
        return ReferenceSets.unmodifiable(this.sectionsWithGlobalEntities);
    }

    public ChunkVertexType getVertexType() {
        return this.vertexType;
    }
}
