package me.jellysquid.mods.sodium.client.gl.device;

import me.jellysquid.mods.sodium.client.gl.tessellation.GlIndexType;

public interface DrawCommandList extends AutoCloseable {
    void multiDrawElementsBaseVertex(MultiDrawBatch batch, GlIndexType indexType);

    /**
     * Embeddium: draws {@code drawCount} commands from the bound {@code GL_DRAW_INDIRECT_BUFFER}, starting at the byte
     * offset {@code indirectOffset} (OpenGL 4.3 or ARB_multi_draw_indirect).
     */
    void multiDrawElementsIndirect(long indirectOffset, int drawCount, int stride, GlIndexType indexType);

    void endTessellating();

    void flush();

    @Override
    default void close() {
        this.flush();
    }
}
