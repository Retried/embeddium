package me.jellysquid.mods.sodium.client.render.chunk.vertex.builder;

import me.jellysquid.mods.sodium.client.render.chunk.terrain.material.Material;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import org.embeddedt.embeddium.render.chunk.sorting.TranslucentQuadAnalyzer;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import java.nio.ByteBuffer;

public class ChunkMeshBufferBuilder {
    private final ChunkVertexEncoder encoder;
    private final int stride;

    private final int initialCapacity;
    private final TranslucentQuadAnalyzer analyzer;

    private ByteBuffer buffer;
    private int count;
    /**
     * With an analyzer, quads are only encoded once all of them are known (they may be split first).
     */
    private boolean encoded;
    private final ChunkVertexEncoder.Vertex scratchVertex = new ChunkVertexEncoder.Vertex();
    private int capacity;
    private int sectionIndex;

    public ChunkMeshBufferBuilder(ChunkVertexType vertexType, int initialCapacity, boolean collectSortState) {
        this.encoder = vertexType.getEncoder();
        this.stride = vertexType.getVertexFormat().getStride();

        this.buffer = null;

        this.capacity = 0;
        this.initialCapacity = initialCapacity;

        this.analyzer = collectSortState ? new TranslucentQuadAnalyzer() : null;
    }

    public void push(ChunkVertexEncoder.Vertex[] vertices, Material material) {
        if (this.analyzer != null) {
            for (ChunkVertexEncoder.Vertex vertex : vertices) {
                this.analyzer.capture(vertex, material);
            }

            return;
        }

        var vertexStart = this.count * this.stride;
        var vertexSize = vertices.length * this.stride;

        if (vertexStart + vertexSize >= this.capacity) {
            this.grow(vertexSize);
        }

        long ptr = MemoryUtil.memAddress(this.buffer, vertexStart);

        for (ChunkVertexEncoder.Vertex vertex : vertices) {
            ptr = this.encoder.write(ptr, material, vertex, this.sectionIndex);
        }

        this.count += vertices.length;
    }

    /**
     * Splits and encodes the captured translucent quads, once.
     */
    private void encodeCapturedQuads() {
        if (this.analyzer == null || this.encoded) {
            return;
        }

        this.encoded = true;

        var analyzer = this.analyzer;
        analyzer.finish();

        int quads = analyzer.quadCount();
        int bytes = quads * 4 * this.stride;

        if (bytes == 0) {
            return;
        }

        if (bytes >= this.capacity) {
            this.grow(bytes - this.capacity + this.stride);
        }

        long ptr = MemoryUtil.memAddress(this.buffer);
        var vertex = this.scratchVertex;

        for (int quad = 0; quad < quads; quad++) {
            Material material = analyzer.getMaterial(quad);

            for (int v = 0; v < 4; v++) {
                analyzer.copyVertex(quad, v, vertex);
                ptr = this.encoder.write(ptr, material, vertex, this.sectionIndex);
            }
        }

        this.count = quads * 4;
    }

    private void grow(int bytesNeeded) {
        // Grow by a factor of 2, or by however many bytes more we need, whichever is larger.
        int newCapacity = Math.max(this.capacity * 2, this.capacity + bytesNeeded);
        // Ensure we allocate at least initialCapacity bytes
        newCapacity = Math.max(newCapacity, this.initialCapacity);


        this.buffer = MemoryUtil.memRealloc(this.buffer, newCapacity);
        this.capacity = newCapacity;
    }

    public void start(int sectionIndex) {
        this.count = 0;
        this.sectionIndex = sectionIndex;
        this.encoded = false;
        if(this.analyzer != null) {
            this.analyzer.clear();
        }
    }

    @Nullable
    public TranslucentQuadAnalyzer.SortState getSortState() {
        if (this.analyzer == null) {
            return null;
        }

        this.encodeCapturedQuads();
        return this.analyzer.getSortState();
    }

    public void destroy() {
        if (this.buffer != null) {
            MemoryUtil.memFree(this.buffer);
        }

        this.buffer = null;
        this.capacity = 0;
    }

    public boolean isEmpty() {
        this.encodeCapturedQuads();
        return this.count == 0;
    }

    public ByteBuffer slice() {
        this.encodeCapturedQuads();

        if (this.isEmpty()) {
            throw new IllegalStateException("No vertex data in buffer");
        }

        return MemoryUtil.memSlice(this.buffer, 0, this.stride * this.count);
    }

    public int count() {
        this.encodeCapturedQuads();
        return this.count;
    }
}
