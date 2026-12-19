package me.jellysquid.mods.sodium.client.render.viewport.frustum;

import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

public final class SimpleFrustum implements Frustum {
    private final FrustumIntersection frustum;

    /**
     * Embeddium: the combined projection * model-view matrix this frustum was made from, kept so that a widened copy
     * can be created for the asynchronous occlusion culler. Null if unknown.
     */
    private final @Nullable Matrix4fc matrix;

    public SimpleFrustum(FrustumIntersection frustumIntersection) {
        this(frustumIntersection, null);
    }

    public SimpleFrustum(FrustumIntersection frustumIntersection, @Nullable Matrix4fc matrix) {
        this.frustum = frustumIntersection;
        this.matrix = matrix;
    }

    @Override
    public boolean testAab(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        return this.frustum.testAab(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Embeddium: returns a frustum whose side planes are opened up so that the tangent of each half field of view is
     * multiplied by {@code factor} (near and far planes stay the same), or null if the matrix is not known.
     * Scaling the clip-space x and y coordinates by {@code 1 / factor} is the same as widening the view.
     */
    public @Nullable SimpleFrustum widened(float factor) {
        if (this.matrix == null) {
            return null;
        }

        var scaled = new Matrix4f().scaling(1.0f / factor, 1.0f / factor, 1.0f).mul(this.matrix);

        return new SimpleFrustum(new FrustumIntersection(scaled, false), scaled);
    }
}
