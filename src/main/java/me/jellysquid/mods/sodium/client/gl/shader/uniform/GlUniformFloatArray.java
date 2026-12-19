package me.jellysquid.mods.sodium.client.gl.shader.uniform;

import org.lwjgl.opengl.GL30C;

/**
 * Embeddium: a {@code float[]} uniform, uploaded whole.
 */
public class GlUniformFloatArray extends GlUniform<float[]> {
    public GlUniformFloatArray(int index) {
        super(index);
    }

    @Override
    public void set(float[] value) {
        GL30C.glUniform1fv(this.index, value);
    }
}
