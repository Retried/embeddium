package org.embeddedt.embeddium.render.chunk.sorting;

import me.jellysquid.mods.sodium.client.render.chunk.terrain.material.Material;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.BitSet;

/**
 * Collects the translucent quads of a section while it is meshed, and decides how they must be ordered.
 * <p>
 * Embeddium: the quads are kept unencoded until the section is finished, so that quads which cut through each other
 * can be split first ({@link QuadSplitter}). Sections whose quads face in different directions get a
 * "can be drawn before" graph ({@link QuadOrderGraph}). When that graph has no cycles, one fixed order is correct
 * from every camera position and the section never needs sorting again. Otherwise the graph is used for every
 * sort, with the distance to the camera only breaking the remaining cycles.
 */
public class TranslucentQuadAnalyzer {
    private static final int EXPECTED_QUADS = 256;

    private static final BitSet EMPTY = new BitSet();

    /**
     * Sections with more quads than this are sorted by distance only, as the graph costs O(n^2) to build.
     */
    static final int GRAPH_QUAD_LIMIT = 1024;

    /**
     * Quads are only split in sections with at most this many quads.
     */
    static final int SPLIT_QUAD_LIMIT = 512;

    final QuadStore quads = new QuadStore(EXPECTED_QUADS);
    private final Vector3f globalNormal = new Vector3f();

    private int currentVertex;
    private boolean finished;

    public enum Level {
        /**
         * No sorting is required of the current section.
         */
        NONE,
        /**
         * Sorting is required once during meshing.
         */
        STATIC,
        /**
         * Sorting is required any time the camera moves.
         */
        DYNAMIC;

        public static final Level[] VALUES = values();
    }

    /**
     * @param centers      quad centers, 3 floats per quad
     * @param normalSigns  for {@link Level#STATIC} without a fixed order: quads facing against the shared normal
     * @param sharedNormal for {@link Level#STATIC} without a fixed order: the normal all quads are parallel to
     * @param fixedOrder   for {@link Level#STATIC}: the draw order that is correct from every camera position
     * @param graph        for {@link Level#DYNAMIC}: the order constraints between the quads, or null to sort by distance
     */
    public record SortState(Level level, float[] centers, BitSet normalSigns, Vector3f sharedNormal,
                            @Nullable int[] fixedOrder, @Nullable QuadOrderGraph graph) {
        public static final SortState NONE = new SortState(Level.NONE, null, null, null, null, null);

        public SortState(Level level, float[] centers, BitSet normalSigns, Vector3f sharedNormal) {
            this(level, centers, normalSigns, sharedNormal, null, null);
        }

        public boolean requiresDynamicSorting() {
            return level.ordinal() >= Level.DYNAMIC.ordinal();
        }

        public SortState compactForStorage() {
            if(this == NONE || requiresDynamicSorting()) {
                return this;
            } else {
                return new SortState(level, null, null, null, null, null);
            }
        }
    }

    private static BitSet cloneBits(BitSet bits) {
        if(bits.isEmpty()) {
            return EMPTY;
        } else {
            return (BitSet)bits.clone();
        }
    }

    public void capture(ChunkVertexEncoder.Vertex vertex, Material material) {
        if (this.currentVertex == 0) {
            this.quads.beginQuad(material);
        }

        this.quads.putVertex(this.currentVertex, vertex);

        this.currentVertex = (this.currentVertex + 1) & 3;
    }

    /**
     * Splits quads that cut through each other. Must be called once all quads were captured, before they are read
     * back with {@link #quadCount()} and {@link #copyVertex(int, int, ChunkVertexEncoder.Vertex)}.
     */
    public void finish() {
        if (this.finished) {
            return;
        }

        this.finished = true;

        if (this.currentVertex != 0) {
            // incomplete quad, should never happen; drop it rather than encoding garbage
            this.quads.dropLast();
            this.currentVertex = 0;
        }

        this.quads.computePlanes();

        if (this.quads.count() >= 2 && this.quads.count() <= SPLIT_QUAD_LIMIT) {
            QuadSplitter.splitIntersectingQuads(this.quads);
        }
    }

    public int quadCount() {
        return this.quads.count();
    }

    public Material getMaterial(int quad) {
        return this.quads.material(quad);
    }

    public void copyVertex(int quad, int vertex, ChunkVertexEncoder.Vertex out) {
        this.quads.getVertex(quad, vertex, out);
    }

    public SortState getSortState() {
        this.finish();

        var quads = this.quads;
        int count = quads.count();

        if (count == 0) {
            clear();
            return SortState.NONE;
        }

        float[] centers = quads.centers();

        SortState finalState;

        if (count == 1) {
            finalState = SortState.NONE;
        } else if (this.findSharedNormal()) {
            // All quads are parallel. If they are all in one plane we don't need to sort at all, otherwise one sort
            // along the normal is correct for every camera position.
            if (this.areAllQuadsOnSamePlane(centers)) {
                finalState = SortState.NONE;
            } else {
                finalState = new SortState(Level.STATIC, centers, cloneBits(this.computeNormalSigns()), new Vector3f(this.globalNormal));
            }
        } else if (count <= GRAPH_QUAD_LIMIT) {
            QuadOrderGraph graph = QuadOrderGraph.build(quads);

            int[] fixedOrder = graph != null ? graph.findFixedOrder() : null;

            if (fixedOrder != null) {
                finalState = new SortState(Level.STATIC, centers, null, null, fixedOrder, null);
            } else {
                finalState = new SortState(Level.DYNAMIC, centers, null, null, null, graph);
            }
        } else {
            finalState = new SortState(Level.DYNAMIC, centers, null, null, null, null);
        }

        clear();
        return finalState;
    }

    /**
     * @return true if all quads are (nearly) parallel; {@link #globalNormal} is then their shared normal
     */
    private boolean findSharedNormal() {
        var quads = this.quads;
        this.globalNormal.zero();

        for (int i = 0; i < quads.count(); i++) {
            float nx = quads.normalX(i), ny = quads.normalY(i), nz = quads.normalZ(i);

            if (nx == 0 && ny == 0 && nz == 0) {
                continue;
            }

            if (this.globalNormal.x == 0 && this.globalNormal.y == 0 && this.globalNormal.z == 0) {
                this.globalNormal.set(nx, ny, nz);
                continue;
            }

            // Technically, only 1 and -1 imply that the quads share a normal. However, if the dot products
            // are very, very similar, we pretend they share a normal for optimization purposes. This is an
            // approximation that allows very slightly slanted water in edges of underwater lakes to be counted as
            // STATIC rather than DYNAMIC.
            float dot = this.globalNormal.x * nx + this.globalNormal.y * ny + this.globalNormal.z * nz;

            if (Math.abs(dot) < 0.98f) {
                return false;
            }
        }

        return true;
    }

    private BitSet computeNormalSigns() {
        var quads = this.quads;
        BitSet signs = new BitSet(quads.count());

        for (int i = 0; i < quads.count(); i++) {
            float dot = this.globalNormal.x * quads.normalX(i) + this.globalNormal.y * quads.normalY(i) + this.globalNormal.z * quads.normalZ(i);

            if (dot < 0) {
                // Flag this quad as being flipped relative to the global normal
                signs.set(i);
            }
        }

        return signs;
    }

    private boolean areAllQuadsOnSamePlane(float[] centerArray) {
        // Any plane with the normal (a, b, c) is ax + by + cz = d for some d. As all quads are parallel, they are
        // in one plane if and only if their centers give one value of d.
        float a = globalNormal.x, b = globalNormal.y, c = globalNormal.z;
        float d = a * centerArray[0] + b * centerArray[1] + c * centerArray[2];
        int nQuads = centerArray.length / 3;
        for(int quadIdx = 1; quadIdx < nQuads; quadIdx++) {
            int centerOff = quadIdx * 3;
            float candidateD = a * centerArray[centerOff + 0] + b * centerArray[centerOff + 1] + c * centerArray[centerOff + 2];
            if(!Mth.equal(candidateD, d)) {
                // Different planes
                return false;
            }
        }

        return true;
    }

    public void clear() {
        this.quads.clear();
        this.currentVertex = 0;
        this.globalNormal.zero();
        this.finished = false;
    }

    /**
     * Growable storage of unencoded quads, with their plane and bounds once {@link #computePlanes()} ran.
     */
    static final class QuadStore {
        int count;

        float[] pos;   // 12 per quad
        float[] tex;   // 8 per quad
        int[] color;   // 4 per quad
        int[] light;   // 4 per quad
        Material[] materials;

        // plane: nx, ny, nz, d (n . p = d for points p in the quad's plane, n points to the visible side)
        float[] planes;
        // bounds: minX, minY, minZ, maxX, maxY, maxZ
        float[] bounds;

        QuadStore(int capacity) {
            this.allocate(capacity);
        }

        private void allocate(int capacity) {
            this.pos = new float[capacity * 12];
            this.tex = new float[capacity * 8];
            this.color = new int[capacity * 4];
            this.light = new int[capacity * 4];
            this.materials = new Material[capacity];
            this.planes = new float[capacity * 4];
            this.bounds = new float[capacity * 6];
        }

        private void ensureCapacity(int quads) {
            if (quads <= this.materials.length) {
                return;
            }

            int capacity = Math.max(quads, this.materials.length * 2);

            this.pos = Arrays.copyOf(this.pos, capacity * 12);
            this.tex = Arrays.copyOf(this.tex, capacity * 8);
            this.color = Arrays.copyOf(this.color, capacity * 4);
            this.light = Arrays.copyOf(this.light, capacity * 4);
            this.materials = Arrays.copyOf(this.materials, capacity);
            this.planes = Arrays.copyOf(this.planes, capacity * 4);
            this.bounds = Arrays.copyOf(this.bounds, capacity * 6);
        }

        int count() {
            return this.count;
        }

        void clear() {
            Arrays.fill(this.materials, 0, this.count, null);
            this.count = 0;
        }

        void beginQuad(Material material) {
            this.ensureCapacity(this.count + 1);
            this.materials[this.count] = material;
            this.count++;
        }

        void dropLast() {
            this.count--;
            this.materials[this.count] = null;
        }

        void putVertex(int vertex, ChunkVertexEncoder.Vertex v) {
            this.put(this.count - 1, vertex, v.x, v.y, v.z, v.u, v.v, v.color, v.light);
        }

        void put(int quad, int vertex, float x, float y, float z, float u, float v, int color, int light) {
            int p = quad * 12 + vertex * 3;
            this.pos[p] = x;
            this.pos[p + 1] = y;
            this.pos[p + 2] = z;

            int t = quad * 8 + vertex * 2;
            this.tex[t] = u;
            this.tex[t + 1] = v;

            this.color[quad * 4 + vertex] = color;
            this.light[quad * 4 + vertex] = light;
        }

        /**
         * Appends an empty quad with the material and plane of another quad.
         */
        int appendLike(int source) {
            this.ensureCapacity(this.count + 1);
            int quad = this.count++;
            this.materials[quad] = this.materials[source];
            System.arraycopy(this.planes, source * 4, this.planes, quad * 4, 4);
            return quad;
        }

        void getVertex(int quad, int vertex, ChunkVertexEncoder.Vertex out) {
            int p = quad * 12 + vertex * 3;
            out.x = this.pos[p];
            out.y = this.pos[p + 1];
            out.z = this.pos[p + 2];

            int t = quad * 8 + vertex * 2;
            out.u = this.tex[t];
            out.v = this.tex[t + 1];

            out.color = this.color[quad * 4 + vertex];
            out.light = this.light[quad * 4 + vertex];
        }

        Material material(int quad) {
            return this.materials[quad];
        }

        float x(int quad, int vertex) { return this.pos[quad * 12 + vertex * 3]; }
        float y(int quad, int vertex) { return this.pos[quad * 12 + vertex * 3 + 1]; }
        float z(int quad, int vertex) { return this.pos[quad * 12 + vertex * 3 + 2]; }

        float normalX(int quad) { return this.planes[quad * 4]; }
        float normalY(int quad) { return this.planes[quad * 4 + 1]; }
        float normalZ(int quad) { return this.planes[quad * 4 + 2]; }
        float planeD(int quad) { return this.planes[quad * 4 + 3]; }

        float minBound(int quad, int axis) { return this.bounds[quad * 6 + axis]; }
        float maxBound(int quad, int axis) { return this.bounds[quad * 6 + 3 + axis]; }

        void computePlanes() {
            for (int i = 0; i < this.count; i++) {
                this.computePlane(i);
                this.computeBounds(i);
            }
        }

        private void computePlane(int quad) {
            int p = quad * 12;
            float[] pos = this.pos;

            // the cross product of the diagonals points to the side the quad is visible from (counter-clockwise
            // winding), and also works for triangles stored as quads with a repeated vertex
            float dx0 = pos[p + 6] - pos[p];
            float dy0 = pos[p + 7] - pos[p + 1];
            float dz0 = pos[p + 8] - pos[p + 2];
            float dx1 = pos[p + 9] - pos[p + 3];
            float dy1 = pos[p + 10] - pos[p + 4];
            float dz1 = pos[p + 11] - pos[p + 5];

            float nx = dy0 * dz1 - dz0 * dy1;
            float ny = dz0 * dx1 - dx0 * dz1;
            float nz = dx0 * dy1 - dy0 * dx1;

            float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);

            if (l > 1.0e-12f) {
                nx /= l;
                ny /= l;
                nz /= l;
            } else {
                nx = 0;
                ny = 0;
                nz = 0;
            }

            float d = 0;

            for (int v = 0; v < 4; v++) {
                d += nx * pos[p + v * 3] + ny * pos[p + v * 3 + 1] + nz * pos[p + v * 3 + 2];
            }

            int o = quad * 4;
            this.planes[o] = nx;
            this.planes[o + 1] = ny;
            this.planes[o + 2] = nz;
            this.planes[o + 3] = d / 4;
        }

        void computeBounds(int quad) {
            int p = quad * 12;
            int b = quad * 6;

            for (int axis = 0; axis < 3; axis++) {
                float min = this.pos[p + axis];
                float max = min;

                for (int v = 1; v < 4; v++) {
                    float c = this.pos[p + v * 3 + axis];
                    min = Math.min(min, c);
                    max = Math.max(max, c);
                }

                this.bounds[b + axis] = min;
                this.bounds[b + 3 + axis] = max;
            }
        }

        float[] centers() {
            float[] centers = new float[this.count * 3];

            for (int i = 0; i < this.count; i++) {
                int p = i * 12;

                centers[i * 3] = (this.pos[p] + this.pos[p + 3] + this.pos[p + 6] + this.pos[p + 9]) * 0.25f;
                centers[i * 3 + 1] = (this.pos[p + 1] + this.pos[p + 4] + this.pos[p + 7] + this.pos[p + 10]) * 0.25f;
                centers[i * 3 + 2] = (this.pos[p + 2] + this.pos[p + 5] + this.pos[p + 8] + this.pos[p + 11]) * 0.25f;
            }

            return centers;
        }
    }
}
