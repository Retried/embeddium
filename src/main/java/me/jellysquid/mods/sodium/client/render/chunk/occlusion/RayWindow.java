package me.jellysquid.mods.sodium.client.render.chunk.occlusion;

import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.viewport.CameraTransform;

/**
 * Embeddium: line-of-sight based pruning for the section occlusion graph search.
 *
 * <p>The graph search walks from section to section through faces which are connected by the section's visibility
 * data. A walk like that can turn corners in ways no straight line from the camera can follow, e.g. go far out along
 * a tunnel and then straight up a shaft at the end of it. Sections found only through such paths cannot actually be
 * seen from the camera through that path.</p>
 *
 * <p>For every visited section we keep a conservative axis-aligned box (the "window", relative to the camera) which
 * contains every point of the section that a straight ray from the camera can reach through the path(s) the search
 * took. When stepping into a neighbor through a face, the window is projected from the camera onto that face, clipped
 * to the face, and the rays through the result are clipped to the neighbor. If nothing is left, the neighbor is not
 * entered through this face. Windows from several incoming faces are merged, so the result is always a superset of
 * the real set of visible points, i.e. nothing that can be seen is ever culled. Boxes are padded by one block to
 * account for block models which reach outside of their section.</p>
 *
 * <p>Written from scratch for Embeddium (LGPL-3.0); the idea of using the viewing angle to prune paths comes from the
 * description of the change in Sodium 0.6.</p>
 */
public final class RayWindow {
    /** Padding (in blocks) of section boxes, block models can extend up to one block outside of their section. */
    private static final float MARGIN = 1.0f;

    /** Planes closer to the camera than this (in blocks) are not used for projection, the angles would be unstable. */
    private static final float MIN_DISTANCE = 0.5f;

    /** Extra slack (in blocks) for floating point error when projecting onto a face. */
    private static final float EPSILON = 0.05f;

    private RayWindow() { }

    /**
     * Sets the window of a section to the whole (padded) section. Used where the search starts.
     */
    public static void setFull(RenderSection section, CameraTransform camera) {
        float[] w = section.rayWindow;
        float x = minX(section, camera), y = minY(section, camera), z = minZ(section, camera);

        w[0] = x - MARGIN;
        w[1] = y - MARGIN;
        w[2] = z - MARGIN;
        w[3] = x + 16.0f + MARGIN;
        w[4] = y + 16.0f + MARGIN;
        w[5] = z + 16.0f + MARGIN;
    }

    /**
     * Computes the window of {@code to} for rays which come through the window of {@code from} and cross the face
     * between them in the given direction.
     *
     * @param out Receives the window (6 floats) if the method returns true
     * @return False if no straight ray from the camera can pass from {@code from} into {@code to} through that face
     */
    public static boolean step(RenderSection from, RenderSection to, int direction, CameraTransform camera, float[] out) {
        final int axis;
        final float sign;

        switch (direction) {
            case GraphDirection.WEST -> { axis = 0; sign = -1.0f; }
            case GraphDirection.EAST -> { axis = 0; sign = 1.0f; }
            case GraphDirection.DOWN -> { axis = 1; sign = -1.0f; }
            case GraphDirection.UP -> { axis = 1; sign = 1.0f; }
            case GraphDirection.NORTH -> { axis = 2; sign = -1.0f; }
            default -> { axis = 2; sign = 1.0f; }
        }

        final float[] w = from.rayWindow;

        // Minimum corner of the destination section, relative to the camera
        final float toX = minX(to, camera), toY = minY(to, camera), toZ = minZ(to, camera);
        final float toA = axis == 0 ? toX : axis == 1 ? toY : toZ;

        // Distance from the camera to the shared face, measured along the direction of travel
        final float faceDist = sign > 0.0f ? toA : -(toA + 16.0f);

        // Range of the source window along the direction of travel
        final float nearDist = sign > 0.0f ? w[axis] : -w[axis + 3];
        final float farDist = sign > 0.0f ? w[axis + 3] : -w[axis];

        if (faceDist < MIN_DISTANCE || nearDist < MIN_DISTANCE || farDist < nearDist) {
            // The camera is (almost) in the plane of the face or the window spans the camera's plane, every
            // direction through the face is possible.
            setBox(out, toX, toY, toZ);
            return true;
        }

        // The two axes of the face plane
        final int axisB = axis == 0 ? 1 : 0;
        final int axisC = axis == 2 ? 1 : 2;

        final float toB = axisB == 0 ? toX : toY;
        final float toC = axisC == 1 ? toY : toZ;

        // Padded extents of the destination section (and of the face) along the face's axes
        final float b0 = toB - MARGIN, b1 = toB + 16.0f + MARGIN;
        final float c0 = toC - MARGIN, c1 = toC + 16.0f + MARGIN;

        // Project the source window onto the face plane: for a point p of the window, its ray crosses the plane at
        // p_b * faceDist / p_a. The extremes are found at the window's corners.
        float rb0 = projectMin(w[axisB], nearDist, farDist) * faceDist - EPSILON;
        float rb1 = projectMax(w[axisB + 3], nearDist, farDist) * faceDist + EPSILON;
        float rc0 = projectMin(w[axisC], nearDist, farDist) * faceDist - EPSILON;
        float rc1 = projectMax(w[axisC + 3], nearDist, farDist) * faceDist + EPSILON;

        // Clip to the face
        rb0 = Math.max(rb0, b0);
        rb1 = Math.min(rb1, b1);
        rc0 = Math.max(rc0, c0);
        rc1 = Math.min(rc1, c1);

        if (rb0 > rb1 || rc0 > rc1) {
            return false;
        }

        // Rays through the clipped face rectangle are p(k) = k * r for r in the rectangle, where k = (distance along
        // the travel axis) / faceDist. Find the range of k for which the rays are still inside the destination.
        float kMin = 1.0f;
        float kMax = (faceDist + 16.0f + MARGIN) / faceDist;

        kMin = Math.max(kMin, lowerBound(rb0, rb1, b0, b1));
        kMax = Math.min(kMax, upperBound(rb0, rb1, b0, b1));
        kMin = Math.max(kMin, lowerBound(rc0, rc1, c0, c1));
        kMax = Math.min(kMax, upperBound(rc0, rc1, c0, c1));

        if (kMin > kMax) {
            return false;
        }

        float a0 = faceDist * kMin, a1 = faceDist * kMax;

        if (sign < 0.0f) {
            float t = -a1;
            a1 = -a0;
            a0 = t;
        }

        // Clamp the travel axis to the (padded) destination as well
        a0 = Math.max(a0, toA - MARGIN);
        a1 = Math.min(a1, toA + 16.0f + MARGIN);

        float ob0 = Math.max(Math.min(rb0 * kMin, rb0 * kMax), b0);
        float ob1 = Math.min(Math.max(rb1 * kMin, rb1 * kMax), b1);
        float oc0 = Math.max(Math.min(rc0 * kMin, rc0 * kMax), c0);
        float oc1 = Math.min(Math.max(rc1 * kMin, rc1 * kMax), c1);

        out[axis] = a0;
        out[axis + 3] = a1;
        out[axisB] = ob0;
        out[axisB + 3] = ob1;
        out[axisC] = oc0;
        out[axisC + 3] = oc1;

        return true;
    }

    /**
     * Merges a window into the window of a section (bounding box of both).
     */
    public static void merge(RenderSection section, float[] window) {
        float[] w = section.rayWindow;

        for (int i = 0; i < 3; i++) {
            w[i] = Math.min(w[i], window[i]);
            w[i + 3] = Math.max(w[i + 3], window[i + 3]);
        }
    }

    public static void set(RenderSection section, float[] window) {
        System.arraycopy(window, 0, section.rayWindow, 0, 6);
    }

    // Smallest value of v / d for v >= value (lower bound of the window on this axis) and d in [near, far] (near > 0)
    private static float projectMin(float value, float near, float far) {
        return value >= 0.0f ? value / far : value / near;
    }

    // Largest value of v / d for v <= value (upper bound of the window on this axis) and d in [near, far] (near > 0)
    private static float projectMax(float value, float near, float far) {
        return value >= 0.0f ? value / near : value / far;
    }

    // Lower bound on k > 0 so that [r0, r1] * k still overlaps [lo, hi]
    private static float lowerBound(float r0, float r1, float lo, float hi) {
        float k = 0.0f;

        // r0 * k <= hi
        if (r0 < 0.0f) {
            k = Math.max(k, hi / r0);
        }

        // r1 * k >= lo
        if (r1 > 0.0f) {
            k = Math.max(k, lo / r1);
        }

        return k;
    }

    // Upper bound on k > 0 so that [r0, r1] * k still overlaps [lo, hi]
    private static float upperBound(float r0, float r1, float lo, float hi) {
        float k = Float.POSITIVE_INFINITY;

        // r0 * k <= hi
        if (r0 > 0.0f) {
            k = Math.min(k, hi / r0);
        }

        // r1 * k >= lo
        if (r1 < 0.0f) {
            k = Math.min(k, lo / r1);
        }

        return k;
    }

    private static void setBox(float[] out, float x, float y, float z) {
        out[0] = x - MARGIN;
        out[1] = y - MARGIN;
        out[2] = z - MARGIN;
        out[3] = x + 16.0f + MARGIN;
        out[4] = y + 16.0f + MARGIN;
        out[5] = z + 16.0f + MARGIN;
    }

    private static float minX(RenderSection section, CameraTransform camera) {
        return (float) (section.getOriginX() - camera.intX) - camera.fracX;
    }

    private static float minY(RenderSection section, CameraTransform camera) {
        return (float) (section.getOriginY() - camera.intY) - camera.fracY;
    }

    private static float minZ(RenderSection section, CameraTransform camera) {
        return (float) (section.getOriginZ() - camera.intZ) - camera.fracZ;
    }
}
