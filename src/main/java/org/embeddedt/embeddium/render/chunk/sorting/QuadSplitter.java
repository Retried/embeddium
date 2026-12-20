package org.embeddedt.embeddium.render.chunk.sorting;

/**
 * Splits translucent quads that cut through each other along the other quad's plane.
 * <p>
 * Two quads that intersect have no draw order that is correct from any camera position: each covers the other on
 * one side of the intersection line. After the split, every piece lies on one side of the other quad, and
 * {@link QuadOrderGraph} can order them. Positions, texture coordinates, colors and light are interpolated
 * linearly, so the pieces look exactly like the original quad. A piece with five corners is stored as a quad and a
 * triangle (a quad with a repeated corner), since the index buffer only knows quads.
 * <p>
 * Embeddium clean-room implementation, written from the description of the feature in Sodium 0.6.
 */
final class QuadSplitter {
    private static final float EPSILON = 1.0e-3f;

    /**
     * At most this many quads are added per section, so that a section full of crossing quads (e.g. a modded block
     * made of many intersecting planes) cannot blow up.
     */
    private static final int MAX_ADDED_QUADS = 256;

    private static final int MAX_POLYGON = 8;

    private QuadSplitter() {
    }

    // scratch polygons: x, y, z, u, v per vertex, and color, light
    private static final class Polygon {
        final float[] f = new float[MAX_POLYGON * 5];
        final int[] color = new int[MAX_POLYGON];
        final int[] light = new int[MAX_POLYGON];
        int size;

        void add(float x, float y, float z, float u, float v, int color, int light) {
            int o = this.size * 5;
            this.f[o] = x;
            this.f[o + 1] = y;
            this.f[o + 2] = z;
            this.f[o + 3] = u;
            this.f[o + 4] = v;
            this.color[this.size] = color;
            this.light[this.size] = light;
            this.size++;
        }

        void addFrom(Polygon other, int i) {
            int o = i * 5;
            this.add(other.f[o], other.f[o + 1], other.f[o + 2], other.f[o + 3], other.f[o + 4], other.color[i], other.light[i]);
        }

        void addLerp(Polygon other, int a, int b, float t) {
            int oa = a * 5, ob = b * 5;
            float[] f = other.f;
            this.add(lerp(f[oa], f[ob], t), lerp(f[oa + 1], f[ob + 1], t), lerp(f[oa + 2], f[ob + 2], t),
                    lerp(f[oa + 3], f[ob + 3], t), lerp(f[oa + 4], f[ob + 4], t),
                    lerpBytes(other.color[a], other.color[b], t), lerpShorts(other.light[a], other.light[b], t));
        }
    }

    private static final ThreadLocal<Polygon[]> SCRATCH = ThreadLocal.withInitial(() -> new Polygon[] { new Polygon(), new Polygon(), new Polygon() });

    static void splitIntersectingQuads(TranslucentQuadAnalyzer.QuadStore quads) {
        int maxCount = quads.count() + MAX_ADDED_QUADS;
        Polygon[] scratch = SCRATCH.get();

        for (int i = 0; i < quads.count(); i++) {
            if (isDegenerate(quads, i)) {
                continue;
            }

            for (int j = 0; j < quads.count(); j++) {
                if (i == j || isDegenerate(quads, j) || !boundsOverlap(quads, i, j)) {
                    continue;
                }

                if (!crossesPlane(quads, i, j) || !crossesPlane(quads, j, i)) {
                    continue;
                }

                // a quad with five corners on one side needs two quads, so make sure there is room for three
                if (quads.count() + 2 > maxCount) {
                    return;
                }

                // Splitting only makes quad i smaller, and a smaller piece cannot start to cross a plane that the
                // whole quad did not cross, so the quads before j need not be checked again.
                split(quads, i, j, scratch);
            }
        }
    }

    private static boolean isDegenerate(TranslucentQuadAnalyzer.QuadStore quads, int quad) {
        return quads.normalX(quad) == 0 && quads.normalY(quad) == 0 && quads.normalZ(quad) == 0;
    }

    private static boolean boundsOverlap(TranslucentQuadAnalyzer.QuadStore quads, int a, int b) {
        for (int axis = 0; axis < 3; axis++) {
            if (quads.maxBound(a, axis) < quads.minBound(b, axis) - EPSILON || quads.maxBound(b, axis) < quads.minBound(a, axis) - EPSILON) {
                return false;
            }
        }

        return true;
    }

    private static float distance(TranslucentQuadAnalyzer.QuadStore quads, int quad, int vertex, int plane) {
        return quads.normalX(plane) * quads.x(quad, vertex) + quads.normalY(plane) * quads.y(quad, vertex)
                + quads.normalZ(plane) * quads.z(quad, vertex) - quads.planeD(plane);
    }

    /**
     * @return true if quad has corners clearly on both sides of the plane of the other quad
     */
    private static boolean crossesPlane(TranslucentQuadAnalyzer.QuadStore quads, int quad, int plane) {
        boolean front = false, back = false;

        for (int v = 0; v < 4; v++) {
            float d = distance(quads, quad, v, plane);
            front |= d > EPSILON;
            back |= d < -EPSILON;
        }

        return front && back;
    }

    private static void split(TranslucentQuadAnalyzer.QuadStore quads, int quad, int plane, Polygon[] scratch) {
        Polygon input = scratch[0], front = scratch[1], back = scratch[2];
        input.size = 0;
        front.size = 0;
        back.size = 0;

        int[] colors = quads.color;
        int[] lights = quads.light;
        float[] tex = quads.tex;

        // the quad as a polygon, without repeated corners
        for (int v = 0; v < 4; v++) {
            float x = quads.x(quad, v), y = quads.y(quad, v), z = quads.z(quad, v);

            if (input.size > 0) {
                int last = (input.size - 1) * 5;

                if (input.f[last] == x && input.f[last + 1] == y && input.f[last + 2] == z) {
                    continue;
                }
            }

            input.add(x, y, z, tex[quad * 8 + v * 2], tex[quad * 8 + v * 2 + 1], colors[quad * 4 + v], lights[quad * 4 + v]);
        }

        if (input.size > 1 && input.f[0] == input.f[(input.size - 1) * 5] && input.f[1] == input.f[(input.size - 1) * 5 + 1]
                && input.f[2] == input.f[(input.size - 1) * 5 + 2]) {
            input.size--;
        }

        if (input.size < 3) {
            return;
        }

        float nx = quads.normalX(plane), ny = quads.normalY(plane), nz = quads.normalZ(plane), pd = quads.planeD(plane);

        // Sutherland-Hodgman against the plane, keeping both halves; the winding (and so the visible side) stays
        for (int a = 0; a < input.size; a++) {
            int b = (a + 1) % input.size;

            float da = nx * input.f[a * 5] + ny * input.f[a * 5 + 1] + nz * input.f[a * 5 + 2] - pd;
            float db = nx * input.f[b * 5] + ny * input.f[b * 5 + 1] + nz * input.f[b * 5 + 2] - pd;

            if (da >= 0) {
                front.addFrom(input, a);
            }

            if (da <= 0) {
                back.addFrom(input, a);
            }

            if ((da > 0 && db < 0) || (da < 0 && db > 0)) {
                float t = da / (da - db);
                front.addLerp(input, a, b, t);
                back.addLerp(input, a, b, t);
            }
        }

        if (front.size < 3 || back.size < 3) {
            return;
        }

        writePolygon(quads, quad, quad, front);
        writePolygon(quads, quads.appendLike(quad), quad, back);
    }

    /**
     * Writes a convex polygon as a fan of quads: the first into target, any further ones appended.
     */
    private static void writePolygon(TranslucentQuadAnalyzer.QuadStore quads, int target, int source, Polygon polygon) {
        int quad = target;

        for (int start = 1; start + 1 < polygon.size; start += 2) {
            if (start > 1) {
                quad = quads.appendLike(source);
            }

            int c = start + 1;
            int d = Math.min(start + 2, polygon.size - 1);

            putCorner(quads, quad, 0, polygon, 0);
            putCorner(quads, quad, 1, polygon, start);
            putCorner(quads, quad, 2, polygon, c);
            putCorner(quads, quad, 3, polygon, d);

            quads.computeBounds(quad);
        }
    }

    private static void putCorner(TranslucentQuadAnalyzer.QuadStore quads, int quad, int vertex, Polygon polygon, int i) {
        int o = i * 5;
        quads.put(quad, vertex, polygon.f[o], polygon.f[o + 1], polygon.f[o + 2], polygon.f[o + 3], polygon.f[o + 4],
                polygon.color[i], polygon.light[i]);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static int lerpBytes(int a, int b, float t) {
        int result = 0;

        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xFF;
            int cb = (b >>> shift) & 0xFF;
            result |= (Math.round(lerp(ca, cb, t)) & 0xFF) << shift;
        }

        return result;
    }

    private static int lerpShorts(int a, int b, float t) {
        int lo = Math.round(lerp(a & 0xFFFF, b & 0xFFFF, t)) & 0xFFFF;
        int hi = Math.round(lerp(a >>> 16, b >>> 16, t)) & 0xFFFF;
        return (hi << 16) | lo;
    }
}
