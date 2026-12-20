package org.embeddedt.embeddium.render.chunk.sorting;

import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.ints.IntHeapPriorityQueue;
import org.jetbrains.annotations.Nullable;

/**
 * Order constraints between the translucent quads of one section, for a topological sort.
 * <p>
 * Translucent terrain is drawn with back-face culling, so a quad is only seen from the side its normal points to.
 * Quad A can only cover quad B if the camera is in front of both, some part of A is in front of B's plane and some
 * part of B is behind A's plane. Every such pair gives the edge "draw B before A". This is a necessary condition, so
 * any order that keeps all edges is correct from every camera position that sees both quads. It ignores where the
 * quads are on screen, so it can add edges that are not needed, but never misses one.
 * <ul>
 *     <li>If the whole graph has no cycles, one order is correct from everywhere ({@link #findFixedOrder()}), and the
 *     section never has to be sorted again. This is the common case for glass, ice, water and slime blocks.</li>
 *     <li>Otherwise only the quads the camera can see matter, which often removes the cycles. Cycles that remain are
 *     broken by drawing the farthest quad first ({@link #sort(float[], float, float, float, int[])}).</li>
 * </ul>
 * Embeddium clean-room implementation, written from the description of the feature in Sodium 0.6.
 */
public final class QuadOrderGraph {
    private static final float EPSILON = 1.0e-3f;

    /**
     * Sections with more edges than this fall back to sorting by distance, to bound memory use.
     */
    private static final int MAX_EDGES = 1 << 18;

    private final int quadCount;
    private final float[] planes; // nx, ny, nz, d per quad
    private final float[] radii; // distance from the center to the farthest corner, per quad

    // edges as compressed rows: the successors of quad i ("draw after i") are edgeTargets[edgeStart[i]..edgeStart[i + 1]]
    private final int[] edgeStart;
    private final int[] edgeTargets;

    private QuadOrderGraph(int quadCount, float[] planes, float[] radii, int[] edgeStart, int[] edgeTargets) {
        this.quadCount = quadCount;
        this.planes = planes;
        this.radii = radii;
        this.edgeStart = edgeStart;
        this.edgeTargets = edgeTargets;
    }

    public int getQuadCount() {
        return this.quadCount;
    }

    public int getEdgeCount() {
        return this.edgeTargets.length;
    }

    /**
     * @return the graph, or null if the section has too many order constraints
     */
    @Nullable
    static QuadOrderGraph build(TranslucentQuadAnalyzer.QuadStore quads) {
        int n = quads.count();

        // per quad: the axis its normal is aligned with (0-2) and the direction, or -1 for slanted quads
        int[] axis = new int[n];
        float[] axisSign = new float[n];

        for (int i = 0; i < n; i++) {
            axis[i] = -1;

            float[] normal = { quads.normalX(i), quads.normalY(i), quads.normalZ(i) };

            for (int a = 0; a < 3; a++) {
                if (Math.abs(normal[a]) > 0.99999f) {
                    axis[i] = a;
                    axisSign[i] = Math.signum(normal[a]);
                }
            }
        }

        int[] from = new int[64];
        int[] to = new int[64];
        int edges = 0;

        for (int a = 0; a < n; a++) {
            if (isDegenerate(quads, a)) {
                continue;
            }

            for (int b = a + 1; b < n; b++) {
                if (isDegenerate(quads, b)) {
                    continue;
                }

                if (!canBeSeenTogether(quads, a, b)) {
                    continue;
                }

                // a can cover b: draw b first
                boolean aCoversB = maxDistance(quads, a, b, axis, axisSign) > EPSILON && minDistance(quads, b, a, axis, axisSign) < -EPSILON;
                // b can cover a: draw a first
                boolean bCoversA = maxDistance(quads, b, a, axis, axisSign) > EPSILON && minDistance(quads, a, b, axis, axisSign) < -EPSILON;

                int needed = (aCoversB ? 1 : 0) + (bCoversA ? 1 : 0);

                if (needed == 0) {
                    continue;
                }

                if (edges + needed > MAX_EDGES) {
                    return null;
                }

                if (edges + needed > from.length) {
                    from = IntArrays.grow(from, edges + needed);
                    to = IntArrays.grow(to, edges + needed);
                }

                if (aCoversB) {
                    from[edges] = b;
                    to[edges] = a;
                    edges++;
                }

                if (bCoversA) {
                    from[edges] = a;
                    to[edges] = b;
                    edges++;
                }
            }
        }

        int[] edgeStart = new int[n + 1];

        for (int e = 0; e < edges; e++) {
            edgeStart[from[e] + 1]++;
        }

        for (int i = 0; i < n; i++) {
            edgeStart[i + 1] += edgeStart[i];
        }

        int[] fill = new int[n];
        int[] targets = new int[edges];

        for (int e = 0; e < edges; e++) {
            int f = from[e];
            targets[edgeStart[f] + fill[f]++] = to[e];
        }

        float[] planes = new float[n * 4];
        System.arraycopy(quads.planes, 0, planes, 0, n * 4);

        float[] centers = quads.centers();
        float[] radii = new float[n];

        for (int i = 0; i < n; i++) {
            float max = 0;

            for (int v = 0; v < 4; v++) {
                float dx = quads.x(i, v) - centers[i * 3], dy = quads.y(i, v) - centers[i * 3 + 1], dz = quads.z(i, v) - centers[i * 3 + 2];
                max = Math.max(max, dx * dx + dy * dy + dz * dz);
            }

            radii[i] = (float) Math.sqrt(max) + EPSILON;
        }

        return new QuadOrderGraph(n, planes, radii, edgeStart, targets);
    }

    private static boolean isDegenerate(TranslucentQuadAnalyzer.QuadStore quads, int quad) {
        return quads.normalX(quad) == 0 && quads.normalY(quad) == 0 && quads.normalZ(quad) == 0;
    }

    /**
     * Quads facing in exactly opposite directions are never seen together if their visible half-spaces don't meet,
     * e.g. the two sides of a thin pane.
     */
    private static boolean canBeSeenTogether(TranslucentQuadAnalyzer.QuadStore quads, int a, int b) {
        float dot = quads.normalX(a) * quads.normalX(b) + quads.normalY(a) * quads.normalY(b) + quads.normalZ(a) * quads.normalZ(b);

        if (dot < -0.99999f) {
            // visible from n.p > d_a and from -n.p > d_b, i.e. d_a < n.p < -d_b
            return quads.planeD(a) < -quads.planeD(b) - EPSILON;
        }

        return true;
    }

    /**
     * @return the largest signed distance of a corner of quad to the plane of quad plane
     */
    private static float maxDistance(TranslucentQuadAnalyzer.QuadStore quads, int quad, int plane, int[] axis, float[] axisSign) {
        int a = axis[plane];

        if (a >= 0) {
            return axisSign[plane] > 0 ? quads.maxBound(quad, a) - quads.planeD(plane) : -quads.minBound(quad, a) - quads.planeD(plane);
        }

        float max = Float.NEGATIVE_INFINITY;

        for (int v = 0; v < 4; v++) {
            max = Math.max(max, distance(quads, quad, v, plane));
        }

        return max;
    }

    /**
     * @return the smallest signed distance of a corner of quad to the plane of quad plane
     */
    private static float minDistance(TranslucentQuadAnalyzer.QuadStore quads, int quad, int plane, int[] axis, float[] axisSign) {
        int a = axis[plane];

        if (a >= 0) {
            return axisSign[plane] > 0 ? quads.minBound(quad, a) - quads.planeD(plane) : -quads.maxBound(quad, a) - quads.planeD(plane);
        }

        float min = Float.POSITIVE_INFINITY;

        for (int v = 0; v < 4; v++) {
            min = Math.min(min, distance(quads, quad, v, plane));
        }

        return min;
    }

    private static float distance(TranslucentQuadAnalyzer.QuadStore quads, int quad, int vertex, int plane) {
        return quads.normalX(plane) * quads.x(quad, vertex) + quads.normalY(plane) * quads.y(quad, vertex)
                + quads.normalZ(plane) * quads.z(quad, vertex) - quads.planeD(plane);
    }

    /**
     * @return a draw order that keeps every edge, or null if the graph has a cycle
     */
    @Nullable
    int[] findFixedOrder() {
        int n = this.quadCount;
        int[] inDegree = new int[n];

        for (int target : this.edgeTargets) {
            inDegree[target]++;
        }

        int[] order = new int[n];
        int head = 0, tail = 0;

        for (int i = 0; i < n; i++) {
            if (inDegree[i] == 0) {
                order[tail++] = i;
            }
        }

        while (head < tail) {
            int quad = order[head++];

            for (int e = this.edgeStart[quad]; e < this.edgeStart[quad + 1]; e++) {
                int next = this.edgeTargets[e];

                if (--inDegree[next] == 0) {
                    order[tail++] = next;
                }
            }
        }

        return tail == n ? order : null;
    }

    /**
     * Orders the quads for a camera at (x, y, z), relative to the section origin. Quads the camera cannot see come
     * first. The rest keep every edge between them; when only cycles are left, the farthest remaining quad is drawn
     * next.
     *
     * @param centers quad centers, 3 floats per quad
     * @param order   receives the draw order
     */
    public void sort(float[] centers, float x, float y, float z, int[] order) {
        int n = this.quadCount;
        float[] planes = this.planes;

        boolean[] visible = new boolean[n];
        float[] distance = new float[n];
        // the cone from the camera that contains each quad: unit direction to the center, cos and sin of its half angle
        float[] cone = new float[n * 5];
        int[] byDistance = new int[n];
        int visibleCount = 0;
        int written = 0;

        for (int i = 0; i < n; i++) {
            float side = planes[i * 4] * x + planes[i * 4 + 1] * y + planes[i * 4 + 2] * z - planes[i * 4 + 3];

            if (side > 0) {
                visible[i] = true;

                float dx = centers[i * 3] - x, dy = centers[i * 3 + 1] - y, dz = centers[i * 3 + 2] - z;
                float dist2 = dx * dx + dy * dy + dz * dz;
                distance[i] = dist2;
                byDistance[visibleCount++] = i;

                float r = this.radii[i];

                if (dist2 <= r * r) {
                    // the camera is inside the bounding sphere: the quad may cover anything
                    cone[i * 5 + 3] = -1;
                    cone[i * 5 + 4] = 0;
                } else {
                    float dist = (float) Math.sqrt(dist2);
                    float sin = r / dist;
                    cone[i * 5] = dx / dist;
                    cone[i * 5 + 1] = dy / dist;
                    cone[i * 5 + 2] = dz / dist;
                    cone[i * 5 + 3] = (float) Math.sqrt(1 - sin * sin);
                    cone[i * 5 + 4] = sin;
                }
            } else {
                // culled, so its place doesn't matter
                order[written++] = i;
            }
        }

        int[] inDegree = new int[n];
        // edges that matter from this camera: both quads are visible and may overlap on screen
        boolean[] active = new boolean[this.edgeTargets.length];

        for (int quad = 0; quad < n; quad++) {
            if (!visible[quad]) {
                continue;
            }

            for (int e = this.edgeStart[quad]; e < this.edgeStart[quad + 1]; e++) {
                int next = this.edgeTargets[e];

                if (visible[next] && conesOverlap(cone, quad, next)) {
                    active[e] = true;
                    inDegree[next]++;
                }
            }
        }

        // farthest first
        IntArrays.quickSort(byDistance, 0, visibleCount, (a, b) -> Float.compare(distance[b], distance[a]));

        IntHeapPriorityQueue ready = new IntHeapPriorityQueue(Math.max(1, visibleCount), (a, b) -> Float.compare(distance[b], distance[a]));

        for (int k = 0; k < visibleCount; k++) {
            int quad = byDistance[k];

            if (inDegree[quad] == 0) {
                ready.enqueue(quad);
            }
        }

        boolean[] done = new boolean[n];
        int nextFarthest = 0;
        int remaining = visibleCount;

        while (remaining > 0) {
            int quad;

            if (!ready.isEmpty()) {
                quad = ready.dequeueInt();

                if (done[quad]) {
                    continue;
                }
            } else {
                // only cycles are left: break one at the farthest quad
                while (done[byDistance[nextFarthest]]) {
                    nextFarthest++;
                }

                quad = byDistance[nextFarthest];
            }

            done[quad] = true;
            remaining--;
            order[written++] = quad;

            for (int e = this.edgeStart[quad]; e < this.edgeStart[quad + 1]; e++) {
                int next = this.edgeTargets[e];

                if (active[e] && !done[next] && --inDegree[next] == 0) {
                    ready.enqueue(next);
                }
            }
        }
    }

    private static boolean conesOverlap(float[] cone, int a, int b) {
        float cosA = cone[a * 5 + 3], cosB = cone[b * 5 + 3];

        if (cosA < 0 || cosB < 0) {
            return true;
        }

        // the angle between the directions is at most the sum of the half angles
        float cosBetween = cone[a * 5] * cone[b * 5] + cone[a * 5 + 1] * cone[b * 5 + 1] + cone[a * 5 + 2] * cone[b * 5 + 2];
        float cosSum = cosA * cosB - cone[a * 5 + 4] * cone[b * 5 + 4];

        return cosBetween >= cosSum - 1.0e-4f;
    }
}
