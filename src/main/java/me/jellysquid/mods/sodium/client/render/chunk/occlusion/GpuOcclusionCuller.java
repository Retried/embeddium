package me.jellysquid.mods.sodium.client.render.chunk.occlusion;

import com.mojang.blaze3d.platform.GlStateManager;
import me.jellysquid.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import me.jellysquid.mods.sodium.client.render.chunk.LocalSectionIndex;
import me.jellysquid.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import me.jellysquid.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import me.jellysquid.mods.sodium.client.render.chunk.region.GpuSlotAllocator;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;
import me.jellysquid.mods.sodium.client.util.iterator.ByteIterator;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;

/**
 * Embeddium: occlusion culling on the GPU, for every graphics card with OpenGL 4.3 (or its extensions).
 *
 * <p>The graph search ({@link OcclusionCuller}) only knows which sections can be seen through which faces of their
 * neighbours. It cannot tell that a section is hidden behind the terrain that was actually drawn, such as everything
 * behind the walls of a large base or a hill. This class asks the GPU instead: right after the opaque terrain of a
 * frame has been drawn (when the depth buffer holds it), the bounding box of every section in the render lists is
 * rasterized against that depth buffer, without writing colour or depth. A fragment shader that only runs for fragments
 * which pass the depth test ({@code early_fragment_tests}) marks the box as visible in a storage buffer.
 *
 * <p>The result is used in one of two ways ({@link Mode}):
 * <ul>
 *     <li>{@link Mode#GPU_DRIVEN} (needs compute shaders and multi-draw-indirect): the result never leaves the GPU.
 *     Every section keeps a fixed entry in a visibility buffer, into which the test writes the number of the frame in
 *     which the section was last seen. Terrain is drawn with {@code glMultiDrawElementsIndirect}; before each pass a
 *     compute shader ({@link GpuCulledDrawCommands}) sets the instance count of the draw commands of hidden sections
 *     to 0. Nothing waits for the GPU and the result is only one frame old (the passes drawn after the test in the
 *     same frame use the test of that frame).</li>
 *     <li>{@link Mode#READBACK} (fallback): the buffer is read back with a fence once the GPU has finished, normally
 *     one or two frames later, and sections whose box had no visible fragment are skipped when the draw commands are
 *     built ({@link RenderRegion#isGpuOccluded}).</li>
 * </ul>
 *
 * <p>The idea is the one Nvidium (LGPL-3.0, by MCRcortex) uses in {@code TemporalTerrainRasterizer} and
 * {@code SectionRasterizer}, where mesh shaders read the result on the GPU. This implementation is Embeddium's own and
 * works with Embeddium's ordinary vertex pipeline.
 *
 * <p>Since the result is always a little old, it is used conservatively:
 * <ul>
 *     <li>Only sections that took part in the newest test can be hidden. A section that entered the view (or was
 *     loaded) since then is always drawn, so turning the camera never shows holes.</li>
 *     <li>Boxes are enlarged by a block, for models that reach out of their section and for depth precision, and by
 *     the distance the camera moves in about three frames.</li>
 *     <li>The sections around the camera are never tested (their boxes would cross the near plane).</li>
 *     <li>A result is thrown away when the camera moved further since the test than the boxes were enlarged by.</li>
 * </ul>
 * When something becomes visible because the camera moved around a corner, it can still appear a frame late.
 */
public final class GpuOcclusionCuller {
    private static final Logger LOGGER = LogManager.getLogger("Embeddium");

    /** Results in flight. With three, the GPU may be up to three frames behind before a test is skipped. */
    private static final int SLOT_COUNT = 3;

    /** How many blocks each section's box is enlarged by in every direction, before movement is added. */
    private static final float BASE_MARGIN = 1.0f;

    /** How many frames of camera movement are added to the margin. */
    private static final float MOVEMENT_FRAMES = 3.0f;

    /** Above this many blocks of camera movement since the previous test, results are cleared (e.g. teleports). */
    private static final double TELEPORT_DISTANCE = 16.0;

    /** Sections this many sections (or fewer) away from the camera's section on every axis are never tested. */
    private static final int NEAR_SECTIONS = 1;

    private static final String VERTEX_SHADER = """
            layout(std430, binding = 0) readonly buffer SectionBoxes {
                vec4 boxes[];
            };

            uniform mat4 u_ProjectionMatrix;
            uniform mat4 u_ModelViewMatrix;
            uniform float u_BoxSize;

            // the index of the box's entry in the visibility buffer
            flat out int v_Index;

            void main() {
                // 14 vertex triangle strip of a unit cube
                int bit = 1 << gl_VertexID;
                vec3 corner = vec3((0x287A & bit) != 0, (0x02AF & bit) != 0, (0x31E3 & bit) != 0);

                vec3 position = boxes[gl_InstanceID].xyz + (corner * u_BoxSize);

                gl_Position = u_ProjectionMatrix * (u_ModelViewMatrix * vec4(position, 1.0));
                v_Index = floatBitsToInt(boxes[gl_InstanceID].w);
            }
            """;

    private static final String FRAGMENT_SHADER = """
            // only run for fragments which pass the depth test against the terrain that was drawn
            layout(early_fragment_tests) in;

            layout(std430, binding = 1) buffer SectionVisibility {
                int visible[];
            };

            // 1 when the result is read back, the number of the frame when it stays on the GPU
            uniform int u_Value;

            flat in int v_Index;

            void main() {
                if (visible[v_Index] != u_Value) {
                    visible[v_Index] = u_Value;
                }
            }
            """;

    /**
     * Shader header when the context is older than OpenGL 4.3 but has the needed extensions. Minecraft asks for an
     * OpenGL 3.2 core context, and some drivers (e.g. NVIDIA on Windows) then report exactly 3.2 while still offering
     * every extension of newer versions.
     */
    private static final String EXTENSION_HEADER = """
            #version 330 core
            #extension GL_ARB_shader_storage_buffer_object : require
            #extension GL_ARB_shader_image_load_store : require
            #extension GL_ARB_shading_language_420pack : require
            """;

    private static final String CORE_HEADER = """
            #version 430 core
            """;

    private static Boolean supported, gpuDrivenSupported;

    /**
     * Frame counter shared by every culler, so that the test frames stored in the regions stay meaningful when the
     * culler is created again (e.g. after the option was turned off and on). Starts at 1, 0 means "never tested".
     */
    private static int globalFrame;

    /**
     * @return Whether the current OpenGL context can run the GPU test: OpenGL 4.3, or the extensions it needs
     * (storage buffers, early fragment tests and memory barriers, buffer clears, binding points in shaders)
     */
    public static boolean isSupported() {
        if (supported == null) {
            try {
                GLCapabilities caps = GL.getCapabilities();
                supported = isSupported(caps);
                gpuDrivenSupported = supported && GpuCulledDrawCommands.isSupported(caps);
            } catch (Throwable t) {
                // no context on this thread
                return false;
            }
        }

        return supported;
    }

    /**
     * @return Whether the result can stay on the GPU ({@link Mode#GPU_DRIVEN}): compute shaders and
     * multi-draw-indirect on top of {@link #isSupported()}
     */
    public static boolean isGpuDrivenSupported() {
        return isSupported() && gpuDrivenSupported;
    }

    private static boolean isSupported(GLCapabilities caps) {
        return caps.OpenGL43 || hasExtensions(caps);
    }

    private static boolean hasExtensions(GLCapabilities caps) {
        return caps.GL_ARB_shader_storage_buffer_object && caps.GL_ARB_shader_image_load_store &&
                caps.GL_ARB_clear_buffer_object && caps.GL_ARB_shading_language_420pack;
    }

    static String getShaderHeader(String... extensions) {
        if (GL.getCapabilities().OpenGL43) {
            return CORE_HEADER;
        }

        StringBuilder header = new StringBuilder(EXTENSION_HEADER);

        for (String extension : extensions) {
            header.append("#extension ").append(extension).append(" : require\n");
        }

        return header.toString();
    }

    public enum Mode {
        /** The result stays on the GPU and hides draw commands there. */
        GPU_DRIVEN,
        /** The result is read back to the CPU with a fence. */
        READBACK
    }

    private final Mode mode;

    private final int program;
    private final int uniformProjection, uniformModelView, uniformBoxSize, uniformValue;
    private final int vertexArray;

    // READBACK: results in flight
    private final Slot[] slots;
    private int nextSlot;

    // GPU_DRIVEN: one entry per section of every region slot, holding the frame in which the section was last seen
    private final @Nullable GpuCulledDrawCommands drawCommands;
    private int visibilityBuffer;
    private int visibilityCapacity;
    private int drivenBoxBuffer;
    private long drivenBoxData;
    private int drivenBoxCapacity;

    // GPU_DRIVEN: the newest test, and whether draws may use it in this frame
    private int drivenTestFrame;
    private double drivenTestX, drivenTestY, drivenTestZ;
    private float drivenTestMargin;
    private int drawFrame;

    // camera position of the previous test, for the movement margin
    private double lastTestX = Double.NaN, lastTestY, lastTestZ;
    private int lastTestFrame = -1;

    // statistics of the newest applied result, for F3
    private int lastTestedCount, lastHiddenCount;
    private int lastLatencyFrames;
    private int skippedTests;

    private boolean hasOccludedSections;

    public GpuOcclusionCuller() {
        this.mode = isGpuDrivenSupported() ? Mode.GPU_DRIVEN : Mode.READBACK;

        this.program = createProgram();
        this.uniformProjection = GL20C.glGetUniformLocation(this.program, "u_ProjectionMatrix");
        this.uniformModelView = GL20C.glGetUniformLocation(this.program, "u_ModelViewMatrix");
        this.uniformBoxSize = GL20C.glGetUniformLocation(this.program, "u_BoxSize");
        this.uniformValue = GL20C.glGetUniformLocation(this.program, "u_Value");

        this.vertexArray = GL30C.glGenVertexArrays();

        if (this.mode == Mode.GPU_DRIVEN) {
            GpuCulledDrawCommands commands;

            try {
                commands = new GpuCulledDrawCommands();
            } catch (RuntimeException e) {
                GL30C.glDeleteVertexArrays(this.vertexArray);
                GL20C.glDeleteProgram(this.program);
                throw e;
            }

            this.drawCommands = commands;
            this.visibilityBuffer = GL15C.glGenBuffers();
            this.drivenBoxBuffer = GL15C.glGenBuffers();
            this.slots = new Slot[0];
        } else {
            this.drawCommands = null;
            this.slots = new Slot[SLOT_COUNT];

            for (int i = 0; i < SLOT_COUNT; i++) {
                this.slots[i] = new Slot();
            }
        }

        LOGGER.info("GPU occlusion culling: {}", this.mode == Mode.GPU_DRIVEN ?
                "results stay on the GPU (compute shader + multi-draw-indirect)" :
                "results are read back (no compute shaders or multi-draw-indirect)");
    }

    private static int createProgram() {
        String header = getShaderHeader();

        int vertex = compileShader(GL20C.GL_VERTEX_SHADER, header + VERTEX_SHADER);
        int fragment = compileShader(GL20C.GL_FRAGMENT_SHADER, header + FRAGMENT_SHADER);

        return linkProgram("GPU occlusion culling", vertex, fragment);
    }

    static int linkProgram(String name, int... shaders) {
        int program = GL20C.glCreateProgram();

        for (int shader : shaders) {
            GL20C.glAttachShader(program, shader);
        }

        GL20C.glLinkProgram(program);

        for (int shader : shaders) {
            GL20C.glDetachShader(program, shader);
            GL20C.glDeleteShader(shader);
        }

        if (GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS) != GL11C.GL_TRUE) {
            String log = GL20C.glGetProgramInfoLog(program);
            GL20C.glDeleteProgram(program);
            throw new IllegalStateException("Failed to link " + name + " program: " + log);
        }

        return program;
    }

    static int compileShader(int type, String source) {
        int shader = GL20C.glCreateShader(type);
        GL20C.glShaderSource(shader, source);
        GL20C.glCompileShader(shader);

        if (GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) != GL11C.GL_TRUE) {
            String log = GL20C.glGetShaderInfoLog(shader);
            GL20C.glDeleteShader(shader);
            throw new IllegalStateException("Failed to compile GPU occlusion culling shader: " + log);
        }

        return shader;
    }

    public Mode getMode() {
        return this.mode;
    }

    /**
     * Called once per frame before terrain is drawn. In {@link Mode#READBACK} takes the newest result the GPU has
     * finished, if any, into the regions' occlusion masks. In {@link Mode#GPU_DRIVEN} decides whether the draws of this
     * frame may use the newest test.
     */
    public void beginFrame(Collection<RenderRegion> regions, double cameraX, double cameraY, double cameraZ, boolean enabled) {
        globalFrame++;

        if (this.mode == Mode.GPU_DRIVEN) {
            this.beginDrivenFrame(cameraX, cameraY, cameraZ, enabled);
            return;
        }

        if (!enabled) {
            this.clearAll(regions);
            this.discardPending();
            return;
        }

        Slot newest = null;

        for (Slot slot : this.slots) {
            if (slot.fence == 0L) {
                continue;
            }

            int status = GL32C.glClientWaitSync(slot.fence, 0, 0L);

            if (status == GL32C.GL_ALREADY_SIGNALED || status == GL32C.GL_CONDITION_SATISFIED) {
                if (newest == null || slot.frame > newest.frame) {
                    if (newest != null) {
                        newest.release();
                    }

                    newest = slot;
                } else {
                    slot.release();
                }
            } else if (status == GL32C.GL_WAIT_FAILED) {
                slot.release();
            }
        }

        if (newest == null) {
            return;
        }

        try {
            double dx = cameraX - newest.cameraX, dy = cameraY - newest.cameraY, dz = cameraZ - newest.cameraZ;

            if ((dx * dx) + (dy * dy) + (dz * dz) > (newest.margin * newest.margin)) {
                // the camera moved further than the boxes were enlarged by, so the result is no longer safe
                this.clearAll(regions);
                return;
            }

            this.apply(regions, newest);
        } finally {
            newest.release();
        }
    }

    private void beginDrivenFrame(double cameraX, double cameraY, double cameraZ, boolean enabled) {
        this.drawFrame = 0;

        if (this.drawCommands != null) {
            this.drawCommands.beginFrame();
        }

        if (!enabled) {
            // tests that are paused (e.g. while frames are recorded) must not be used once they resume
            this.drivenTestFrame = 0;
            return;
        }

        if (this.drivenTestFrame == 0) {
            return;
        }

        double dx = cameraX - this.drivenTestX, dy = cameraY - this.drivenTestY, dz = cameraZ - this.drivenTestZ;

        if ((dx * dx) + (dy * dy) + (dz * dz) <= (this.drivenTestMargin * this.drivenTestMargin)) {
            this.drawFrame = this.drivenTestFrame;
        }
    }

    private void apply(Collection<RenderRegion> regions, Slot slot) {
        IntBuffer results = slot.readBack();

        this.clearAll(regions);

        int hidden = 0;

        for (int i = 0; i < slot.count; i++) {
            if (results.get(i) == 0) {
                // a region unloaded since the test is no longer drawn, so setting its bit does no harm
                slot.regions[i].setGpuOccluded(slot.sectionIndices[i]);
                hidden++;
            }
        }

        this.hasOccludedSections = hidden > 0;
        this.lastTestedCount = slot.count;
        this.lastHiddenCount = hidden;
        this.lastLatencyFrames = globalFrame - slot.frame;
    }

    private void clearAll(Collection<RenderRegion> regions) {
        if (!this.hasOccludedSections) {
            return;
        }

        for (RenderRegion region : regions) {
            region.clearGpuOcclusion();
        }

        this.hasOccludedSections = false;
        this.lastHiddenCount = 0;
    }

    private void discardPending() {
        for (Slot slot : this.slots) {
            slot.release();
        }
    }

    /**
     * Called right after the opaque terrain was drawn, while the depth buffer holds it. Rasterizes the boxes of the
     * sections in the render lists against it. Must be called with the main framebuffer bound.
     */
    public void runTest(ChunkRenderMatrices matrices, SortedRenderLists renderLists, double cameraX, double cameraY, double cameraZ) {
        if (this.lastTestFrame == globalFrame) {
            // only the first terrain pass of a frame is tested (other mods may draw terrain again for other views)
            return;
        }

        this.lastTestFrame = globalFrame;

        Slot slot = null;

        if (this.mode == Mode.READBACK) {
            slot = this.slots[this.nextSlot];

            if (slot.fence != 0L) {
                // the GPU is too far behind, try again next frame
                this.skippedTests++;
                return;
            }
        }

        double moved = 0.0;

        if (!Double.isNaN(this.lastTestX)) {
            double dx = cameraX - this.lastTestX, dy = cameraY - this.lastTestY, dz = cameraZ - this.lastTestZ;
            moved = Math.sqrt((dx * dx) + (dy * dy) + (dz * dz));
        }

        this.lastTestX = cameraX;
        this.lastTestY = cameraY;
        this.lastTestZ = cameraZ;

        if (moved > TELEPORT_DISTANCE) {
            return;
        }

        float margin = BASE_MARGIN + (float) (moved * MOVEMENT_FRAMES);
        float boxSize = 16.0f + (2.0f * margin);

        if (slot == null) {
            this.runDrivenTest(matrices, renderLists, cameraX, cameraY, cameraZ, margin, boxSize);
            return;
        }

        int count = this.collectBoxes(slot, renderLists, cameraX, cameraY, cameraZ, margin);

        if (count == 0) {
            return;
        }

        slot.upload(count);

        this.draw(slot.boxBuffer, slot.visibilityBuffer, matrices, count, boxSize, 1);

        // make the shader's writes visible to glGetBufferSubData
        GL42C.glMemoryBarrier(GL42C.GL_BUFFER_UPDATE_BARRIER_BIT);

        slot.count = count;
        slot.frame = globalFrame;
        slot.margin = margin;
        slot.cameraX = cameraX;
        slot.cameraY = cameraY;
        slot.cameraZ = cameraZ;
        slot.fence = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);

        this.nextSlot = (this.nextSlot + 1) % SLOT_COUNT;
    }

    private void runDrivenTest(ChunkRenderMatrices matrices, SortedRenderLists renderLists, double cameraX, double cameraY, double cameraZ,
                               float margin, float boxSize) {
        int frame = globalFrame;
        int count = 0;

        for (BoxIterator it = new BoxIterator(renderLists, cameraX, cameraY, cameraZ); it.next(); ) {
            this.ensureDrivenBoxCapacity(count + 1);

            putBox(this.drivenBoxData + ((long) count * 16L), it, cameraX, cameraY, cameraZ, margin,
                    it.region.getGpuVisibilityIndex(it.sectionIndex));

            // the GPU runs the test before any later draw, so the draws after this point may already use it
            it.region.setGpuTestFrame(it.sectionIndex, frame);

            count++;
        }

        this.lastTestedCount = count;
        this.lastLatencyFrames = 1;

        if (count == 0) {
            this.drivenTestFrame = 0;
            this.drawFrame = 0;
            return;
        }

        this.ensureVisibilityCapacity(GpuSlotAllocator.getSlotLimit() * RenderRegion.REGION_SIZE);

        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.drivenBoxBuffer);
        // orphan, so the driver does not wait for the GPU to finish reading the previous contents
        GL15C.nglBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, (long) count * 16L, this.drivenBoxData, GL15C.GL_STREAM_DRAW);
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, 0);

        this.draw(this.drivenBoxBuffer, this.visibilityBuffer, matrices, count, boxSize, frame);

        // make the shader's writes visible to the compute shader that hides draw commands
        GL42C.glMemoryBarrier(GL43C.GL_SHADER_STORAGE_BARRIER_BIT);

        this.drivenTestFrame = frame;
        this.drivenTestX = cameraX;
        this.drivenTestY = cameraY;
        this.drivenTestZ = cameraZ;
        this.drivenTestMargin = margin;

        // the rest of this frame is drawn from the same camera position
        this.drawFrame = frame;
    }

    private void ensureDrivenBoxCapacity(int required) {
        if (required <= this.drivenBoxCapacity) {
            return;
        }

        int capacity = Math.max(1024, Integer.highestOneBit(required - 1) << 1);
        this.drivenBoxData = MemoryUtil.nmemRealloc(this.drivenBoxData, (long) capacity * 16L);
        this.drivenBoxCapacity = capacity;
    }

    private void ensureVisibilityCapacity(int required) {
        if (required <= this.visibilityCapacity) {
            return;
        }

        int capacity = Math.max(RenderRegion.REGION_SIZE * 256, Integer.highestOneBit(required - 1) << 1);

        // The old contents are not needed: only the test that is about to run is used from now on.
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.visibilityBuffer);
        GL15C.nglBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, (long) capacity * 4L, 0L, GL15C.GL_DYNAMIC_DRAW);
        GL43C.glClearBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, GL30C.GL_R32I, GL30C.GL_RED_INTEGER, GL11C.GL_INT, (ByteBuffer) null);
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, 0);

        this.visibilityCapacity = capacity;
    }

    private int collectBoxes(Slot slot, SortedRenderLists renderLists, double cameraX, double cameraY, double cameraZ, float margin) {
        int count = 0;

        for (BoxIterator it = new BoxIterator(renderLists, cameraX, cameraY, cameraZ); it.next(); ) {
            slot.ensureCapacity(count + 1);

            putBox(slot.boxData + ((long) count * 16L), it, cameraX, cameraY, cameraZ, margin, count);

            slot.regions[count] = it.region;
            slot.sectionIndices[count] = (short) it.sectionIndex;

            count++;
        }

        return count;
    }

    private static void putBox(long pBox, BoxIterator it, double cameraX, double cameraY, double cameraZ, float margin, int visibilityIndex) {
        MemoryUtil.memPutFloat(pBox, (float) ((it.sectionX << 4) - cameraX) - margin);
        MemoryUtil.memPutFloat(pBox + 4L, (float) ((it.sectionY << 4) - cameraY) - margin);
        MemoryUtil.memPutFloat(pBox + 8L, (float) ((it.sectionZ << 4) - cameraZ) - margin);
        MemoryUtil.memPutInt(pBox + 12L, visibilityIndex);
    }

    /**
     * Walks the sections with geometry in the render lists, leaving out the ones around the camera.
     */
    private static final class BoxIterator {
        private final Iterator<ChunkRenderList> lists;
        private final int cameraSectionX, cameraSectionY, cameraSectionZ;

        private ByteIterator sections;

        RenderRegion region;
        int sectionIndex;
        int sectionX, sectionY, sectionZ;

        BoxIterator(SortedRenderLists renderLists, double cameraX, double cameraY, double cameraZ) {
            this.lists = renderLists.iterator();
            this.cameraSectionX = ((int) Math.floor(cameraX)) >> 4;
            this.cameraSectionY = ((int) Math.floor(cameraY)) >> 4;
            this.cameraSectionZ = ((int) Math.floor(cameraZ)) >> 4;
        }

        boolean next() {
            while (true) {
                while (this.sections == null || !this.sections.hasNext()) {
                    if (!this.lists.hasNext()) {
                        return false;
                    }

                    ChunkRenderList renderList = this.lists.next();
                    this.region = renderList.getRegion();
                    this.sections = renderList.sectionsWithGeometryIterator(false);
                }

                int sectionIndex = this.sections.nextByteAsInt();

                int sectionX = this.region.getChunkX() + LocalSectionIndex.unpackX(sectionIndex);
                int sectionY = this.region.getChunkY() + LocalSectionIndex.unpackY(sectionIndex);
                int sectionZ = this.region.getChunkZ() + LocalSectionIndex.unpackZ(sectionIndex);

                if (Math.abs(sectionX - this.cameraSectionX) <= NEAR_SECTIONS &&
                        Math.abs(sectionY - this.cameraSectionY) <= NEAR_SECTIONS &&
                        Math.abs(sectionZ - this.cameraSectionZ) <= NEAR_SECTIONS) {
                    continue;
                }

                this.sectionIndex = sectionIndex;
                this.sectionX = sectionX;
                this.sectionY = sectionY;
                this.sectionZ = sectionZ;

                return true;
            }
        }
    }

    private void draw(int boxBuffer, int visibilityBuffer, ChunkRenderMatrices matrices, int count, float boxSize, int value) {
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(GL11C.GL_LEQUAL);
        GlStateManager._depthMask(false);
        GlStateManager._colorMask(false, false, false, false);
        GlStateManager._disableCull();
        GlStateManager._disableBlend();

        GlStateManager._glUseProgram(this.program);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer matrix = stack.mallocFloat(16);
            matrices.projection().get(matrix);
            GL20C.glUniformMatrix4fv(this.uniformProjection, false, matrix);
            matrices.modelView().get(matrix);
            GL20C.glUniformMatrix4fv(this.uniformModelView, false, matrix);
        }

        GL20C.glUniform1f(this.uniformBoxSize, boxSize);
        GL20C.glUniform1i(this.uniformValue, value);

        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 0, boxBuffer);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 1, visibilityBuffer);

        GL30C.glBindVertexArray(this.vertexArray);
        GL31C.glDrawArraysInstanced(GL11C.GL_TRIANGLE_STRIP, 0, 14, count);
        GL30C.glBindVertexArray(0);

        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 0, 0);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 1, 0);

        GlStateManager._glUseProgram(0);

        GlStateManager._colorMask(true, true, true, true);
        GlStateManager._depthMask(true);
        GlStateManager._enableCull();
        GlStateManager._disableDepthTest();
    }

    /**
     * {@link Mode#GPU_DRIVEN} only: the frame of the test that the draws of this pass may use, or 0 when draws must not
     * be culled (no usable test).
     */
    public int getDrawFrame() {
        return this.drawFrame;
    }

    /**
     * {@link Mode#GPU_DRIVEN} only: the reference a draw command of the section passes to the compute shader, or -1 when
     * the section was not part of the test in use and must be drawn.
     */
    public static int getVisibilityReference(RenderRegion region, int sectionIndex, int drawFrame) {
        return region.getGpuTestFrame(sectionIndex) == drawFrame ? region.getGpuVisibilityIndex(sectionIndex) : -1;
    }

    /**
     * {@link Mode#GPU_DRIVEN} only: the draw commands that the terrain renderer fills for each pass.
     */
    public @Nullable GpuCulledDrawCommands getDrawCommands() {
        return this.drawCommands;
    }

    public int getVisibilityBuffer() {
        return this.visibilityBuffer;
    }

    /**
     * @return Whether any section is currently hidden by this culler
     */
    public boolean hasOccludedSections() {
        return this.hasOccludedSections;
    }

    public String getDebugString() {
        if (this.mode == Mode.GPU_DRIVEN) {
            var commands = this.drawCommands;
            return String.format("GPU Occlusion: GPU-driven, %d sections tested, %d draws checked%s", this.lastTestedCount,
                    commands != null ? commands.getLastCheckedCount() : 0, this.drawFrame == 0 ? " (waiting)" : "");
        }

        return String.format("GPU Occlusion: %d/%d hidden, %d frames old%s", this.lastHiddenCount, this.lastTestedCount,
                this.lastLatencyFrames, this.skippedTests > 0 ? (", " + this.skippedTests + " skipped") : "");
    }

    public int getLastHiddenCount() {
        return this.lastHiddenCount;
    }

    public int getLastTestedCount() {
        return this.lastTestedCount;
    }

    public void delete(Collection<RenderRegion> regions) {
        this.hasOccludedSections = true;
        this.clearAll(regions);

        for (Slot slot : this.slots) {
            slot.delete();
        }

        if (this.drawCommands != null) {
            this.drawCommands.delete();
            GL15C.glDeleteBuffers(this.visibilityBuffer);
            GL15C.glDeleteBuffers(this.drivenBoxBuffer);

            if (this.drivenBoxData != 0L) {
                MemoryUtil.nmemFree(this.drivenBoxData);
                this.drivenBoxData = 0L;
            }
        }

        GL30C.glDeleteVertexArrays(this.vertexArray);
        GL20C.glDeleteProgram(this.program);
    }

    private static final class Slot {
        private final int boxBuffer = GL15C.glGenBuffers();
        private final int visibilityBuffer = GL15C.glGenBuffers();

        private int capacity;
        private long boxData;
        private IntBuffer results;

        private RenderRegion[] regions = new RenderRegion[0];
        private short[] sectionIndices = new short[0];

        private int count;
        private int frame;
        private float margin;
        private double cameraX, cameraY, cameraZ;

        private long fence;

        private void ensureCapacity(int required) {
            if (required <= this.capacity) {
                return;
            }

            int capacity = Math.max(1024, Integer.highestOneBit(required - 1) << 1);

            this.boxData = MemoryUtil.nmemRealloc(this.boxData, (long) capacity * 16L);
            this.regions = Arrays.copyOf(this.regions, capacity);
            this.sectionIndices = Arrays.copyOf(this.sectionIndices, capacity);

            if (this.results != null) {
                MemoryUtil.memFree(this.results);
            }

            this.results = MemoryUtil.memAllocInt(capacity);
            this.capacity = capacity;
        }

        private void upload(int count) {
            long boxBytes = (long) count * 16L;
            long visibilityBytes = (long) count * 4L;

            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.boxBuffer);
            // orphan, so the driver does not wait for the GPU to finish reading the previous contents
            GL15C.nglBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, boxBytes, this.boxData, GL15C.GL_STREAM_DRAW);

            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.visibilityBuffer);
            GL15C.nglBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, visibilityBytes, 0L, GL15C.GL_STREAM_READ);
            GL43C.glClearBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, GL30C.GL_R32I, GL30C.GL_RED_INTEGER, GL11C.GL_INT, (ByteBuffer) null);

            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, 0);
        }

        private IntBuffer readBack() {
            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.visibilityBuffer);
            GL15C.nglGetBufferSubData(GL43C.GL_SHADER_STORAGE_BUFFER, 0L, (long) this.count * 4L, MemoryUtil.memAddress(this.results));
            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, 0);

            return this.results;
        }

        private void release() {
            if (this.fence != 0L) {
                GL32C.glDeleteSync(this.fence);
                this.fence = 0L;
            }

            // don't keep unloaded regions alive
            Arrays.fill(this.regions, 0, this.count, null);
            this.count = 0;
        }

        private void delete() {
            this.release();

            GL15C.glDeleteBuffers(this.boxBuffer);
            GL15C.glDeleteBuffers(this.visibilityBuffer);

            if (this.boxData != 0L) {
                MemoryUtil.nmemFree(this.boxData);
                this.boxData = 0L;
            }

            if (this.results != null) {
                MemoryUtil.memFree(this.results);
                this.results = null;
            }
        }
    }
}
