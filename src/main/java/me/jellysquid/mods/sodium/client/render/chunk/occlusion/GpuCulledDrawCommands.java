package me.jellysquid.mods.sodium.client.render.chunk.occlusion;

import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL40C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

/**
 * Embeddium: the draw commands of one terrain pass for {@link GpuOcclusionCuller.Mode#GPU_DRIVEN}.
 *
 * <p>The terrain renderer adds every draw it would otherwise pass to {@code glMultiDrawElementsBaseVertex}, together
 * with the section's entry in the culler's visibility buffer (or -1 for "always draw"). {@link #upload} copies them to
 * the GPU, where a compute shader sets the instance count of each command whose section was not seen in the test to 0.
 * The renderer then draws each region's range of commands with {@code glMultiDrawElementsIndirect}. The CPU never
 * learns which sections were hidden, so nothing has to wait for the GPU.
 */
public final class GpuCulledDrawCommands {
    /** {@code DrawElementsIndirectCommand}: count, instanceCount, firstIndex, baseVertex, baseInstance */
    public static final int COMMAND_STRIDE = 20;

    private static final int WORK_GROUP_SIZE = 64;

    private static final String COMPUTE_SHADER = """
            layout(local_size_x = 64) in;

            layout(std430, binding = 0) readonly buffer SectionVisibility {
                int visible[];
            };

            layout(std430, binding = 1) readonly buffer CommandSections {
                int sections[];
            };

            layout(std430, binding = 2) buffer DrawCommands {
                uint commands[];
            };

            // the frame of the test in use: a section is visible when it was seen in that frame (or later)
            uniform int u_Frame;
            uniform uint u_CommandCount;

            void main() {
                uint index = gl_GlobalInvocationID.x;

                if (index >= u_CommandCount) {
                    return;
                }

                int section = sections[index];

                if (section >= 0 && visible[section] < u_Frame) {
                    // instanceCount
                    commands[(index * 5u) + 1u] = 0u;
                }
            }
            """;

    /**
     * @return Whether the context has compute shaders and multi-draw-indirect (OpenGL 4.3, or their extensions)
     */
    static boolean isSupported(GLCapabilities caps) {
        return caps.OpenGL43 || (caps.GL_ARB_compute_shader && caps.GL_ARB_multi_draw_indirect && caps.GL_ARB_draw_indirect);
    }

    private final int program;
    private final int uniformFrame, uniformCommandCount;

    private final int commandBuffer = GL15C.glGenBuffers();
    private final int sectionBuffer = GL15C.glGenBuffers();

    private long commandData, sectionData;
    private int capacity;
    private int size;
    private int culledCount;

    private int checkedThisFrame, lastCheckedCount;

    GpuCulledDrawCommands() {
        String header = GpuOcclusionCuller.getShaderHeader("GL_ARB_compute_shader");

        int program;

        try {
            program = GpuOcclusionCuller.linkProgram("GPU draw culling",
                    GpuOcclusionCuller.compileShader(GL43C.GL_COMPUTE_SHADER, header + COMPUTE_SHADER));
        } catch (RuntimeException e) {
            GL15C.glDeleteBuffers(this.commandBuffer);
            GL15C.glDeleteBuffers(this.sectionBuffer);
            throw e;
        }

        this.program = program;
        this.uniformFrame = GL20C.glGetUniformLocation(program, "u_Frame");
        this.uniformCommandCount = GL20C.glGetUniformLocation(program, "u_CommandCount");
    }

    public void clear() {
        this.size = 0;
        this.culledCount = 0;
    }

    public int size() {
        return this.size;
    }

    /**
     * Adds a draw command. {@code firstIndex} counts indices, not bytes.
     *
     * @param visibilityReference The section's entry in the visibility buffer, or -1 to always draw the command
     */
    public void add(int elementCount, int firstIndex, int baseVertex, int visibilityReference) {
        if (this.size >= this.capacity) {
            this.grow();
        }

        long pCommand = this.commandData + ((long) this.size * COMMAND_STRIDE);
        MemoryUtil.memPutInt(pCommand, elementCount);
        MemoryUtil.memPutInt(pCommand + 4L, 1);
        MemoryUtil.memPutInt(pCommand + 8L, firstIndex);
        MemoryUtil.memPutInt(pCommand + 12L, baseVertex);
        MemoryUtil.memPutInt(pCommand + 16L, 0);

        MemoryUtil.memPutInt(this.sectionData + ((long) this.size * 4L), visibilityReference);

        if (visibilityReference >= 0) {
            this.culledCount++;
        }

        this.size++;
    }

    private void grow() {
        int capacity = Math.max(4096, this.capacity * 2);

        this.commandData = MemoryUtil.nmemRealloc(this.commandData, (long) capacity * COMMAND_STRIDE);
        this.sectionData = MemoryUtil.nmemRealloc(this.sectionData, (long) capacity * 4L);
        this.capacity = capacity;
    }

    /**
     * Copies the commands to the GPU and lets the compute shader hide the ones of sections that were not seen in the
     * test of {@code frame}. Must be called outside of a shader program's use, before {@link #bind()}.
     */
    public void upload(int visibilityBuffer, int frame) {
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, this.commandBuffer);
        // orphan, so the driver does not wait for the previous pass to finish reading the old commands
        GL15C.nglBufferData(GL40C.GL_DRAW_INDIRECT_BUFFER, (long) this.size * COMMAND_STRIDE, this.commandData, GL15C.GL_STREAM_DRAW);
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, 0);

        this.checkedThisFrame += this.culledCount;

        if (this.culledCount == 0) {
            return;
        }

        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.sectionBuffer);
        GL15C.nglBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, (long) this.size * 4L, this.sectionData, GL15C.GL_STREAM_DRAW);
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, 0);

        GlStateManager._glUseProgram(this.program);

        GL20C.glUniform1i(this.uniformFrame, frame);
        GL30C.glUniform1ui(this.uniformCommandCount, this.size);

        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 0, visibilityBuffer);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 1, this.sectionBuffer);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 2, this.commandBuffer);

        GL43C.glDispatchCompute((this.size + WORK_GROUP_SIZE - 1) / WORK_GROUP_SIZE, 1, 1);

        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 0, 0);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 1, 0);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, 2, 0);

        GlStateManager._glUseProgram(0);

        // the draws read the commands written by the compute shader
        GL42C.glMemoryBarrier(GL42C.GL_COMMAND_BARRIER_BIT);
    }

    public void bind() {
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, this.commandBuffer);
    }

    public void unbind() {
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, 0);
    }

    /**
     * Called once per frame: makes the count of the frame that ended available through {@link #getLastCheckedCount()}.
     */
    void beginFrame() {
        this.lastCheckedCount = this.checkedThisFrame;
        this.checkedThisFrame = 0;
    }

    /**
     * @return How many draw commands of the previous frame could be hidden by the compute shader
     */
    public int getLastCheckedCount() {
        return this.lastCheckedCount;
    }

    public void delete() {
        GL15C.glDeleteBuffers(this.commandBuffer);
        GL15C.glDeleteBuffers(this.sectionBuffer);
        GL20C.glDeleteProgram(this.program);

        if (this.commandData != 0L) {
            MemoryUtil.nmemFree(this.commandData);
            MemoryUtil.nmemFree(this.sectionData);
            this.commandData = 0L;
            this.sectionData = 0L;
        }

        this.capacity = 0;
    }
}
