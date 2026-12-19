package me.jellysquid.mods.sodium.client.render.chunk.vertex.format.impl;

import me.jellysquid.mods.sodium.client.gl.attribute.GlVertexAttributeFormat;
import me.jellysquid.mods.sodium.client.gl.attribute.GlVertexFormat;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkMeshAttribute;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import org.lwjgl.system.MemoryUtil;

/**
 * The compact (20 bytes per vertex) chunk vertex format.
 *
 * <p>Embeddium: positions are stored with 20 bits per axis instead of 16 (1/32768 of a block instead of
 * 1/2048) and block texture coordinates with 17 bits instead of 15 (1/65536 of the atlas instead of 1/32768), in the
 * same 20 bytes. This removes visible gaps and z-fighting between finely detailed model parts and texture bleeding on
 * very large block atlases (common in big mod packs). The extra bits come from the light map coordinates, which only
 * need 8 bits each. Layout (little endian):</p>
 * <pre>
 *  0  u16 x, u16 y, u16 z    upper 16 bits of the 20-bit position
 *  6  u8 material, u8 draw   material bits and section index
 *  8  u8 r, g, b, a          color and shade
 * 12  u16 u, u16 v           upper 16 bits of the 17-bit texture coordinates
 * 16  u8 block, u8 sky       light map coordinates
 * 18  u16 low bits           x (4), y (4), z (4), u (1), v (1), unused (2)
 * </pre>
 * Written for Embeddium; the idea to trade light map bits for position precision comes from Sodium 0.6.
 */
public class CompactChunkVertex implements ChunkVertexType {
    public static final GlVertexFormat<ChunkMeshAttribute> VERTEX_FORMAT = GlVertexFormat.builder(ChunkMeshAttribute.class, 20)
            .addElement(ChunkMeshAttribute.POSITION_MATERIAL_MESH, 0, GlVertexAttributeFormat.UNSIGNED_SHORT, 4, false, true)
            .addElement(ChunkMeshAttribute.COLOR_SHADE, 8, GlVertexAttributeFormat.UNSIGNED_BYTE, 4, true, false)
            .addElement(ChunkMeshAttribute.BLOCK_TEXTURE, 12, GlVertexAttributeFormat.UNSIGNED_SHORT, 2, false, true)
            .addElement(ChunkMeshAttribute.LIGHT_TEXTURE, 16, GlVertexAttributeFormat.UNSIGNED_INT, 1, false, true)
            .build();

    public static final int STRIDE = 20;

    private static final int POSITION_BITS = 20;
    private static final int POSITION_LOW_BITS = POSITION_BITS - 16;
    private static final int POSITION_MAX_VALUE = 1 << POSITION_BITS;
    private static final int POSITION_LOW_MASK = (1 << POSITION_LOW_BITS) - 1;

    private static final int TEXTURE_BITS = 17;
    private static final int TEXTURE_MAX_VALUE = 1 << (TEXTURE_BITS - 1); // 1.0, the largest value is 2.0 - epsilon
    private static final int TEXTURE_MAX_ENCODED = (1 << TEXTURE_BITS) - 1;

    private static final float MODEL_ORIGIN = 8.0f;
    private static final float MODEL_RANGE = 32.0f;
    private static final float MODEL_SCALE = MODEL_RANGE / POSITION_MAX_VALUE;
    private static final float MODEL_SCALE_INV = POSITION_MAX_VALUE / MODEL_RANGE;

    private static final float TEXTURE_SCALE = (1.0f / TEXTURE_MAX_VALUE);

    @Override
    public float getTextureScale() {
        return TEXTURE_SCALE;
    }

    @Override
    public float getPositionScale() {
        return MODEL_SCALE;
    }

    @Override
    public float getPositionOffset() {
        return -MODEL_ORIGIN;
    }

    @Override
    public GlVertexFormat<ChunkMeshAttribute> getVertexFormat() {
        return VERTEX_FORMAT;
    }

    @Override
    public ChunkVertexEncoder getEncoder() {
        return (ptr, material, vertex, sectionIndex) -> {
            int x = encodePosition(vertex.x);
            int y = encodePosition(vertex.y);
            int z = encodePosition(vertex.z);

            int u = encodeTexture(vertex.u);
            int v = encodeTexture(vertex.v);

            MemoryUtil.memPutShort(ptr + 0, (short) (x >>> POSITION_LOW_BITS));
            MemoryUtil.memPutShort(ptr + 2, (short) (y >>> POSITION_LOW_BITS));
            MemoryUtil.memPutShort(ptr + 4, (short) (z >>> POSITION_LOW_BITS));

            MemoryUtil.memPutByte(ptr + 6, (byte) (material.bits() & 0xFF));
            MemoryUtil.memPutByte(ptr + 7, (byte) (sectionIndex & 0xFF));

            MemoryUtil.memPutInt(ptr + 8, vertex.color);

            MemoryUtil.memPutShort(ptr + 12, (short) (u >>> 1));
            MemoryUtil.memPutShort(ptr + 14, (short) (v >>> 1));

            int lowBits = (x & POSITION_LOW_MASK)
                    | ((y & POSITION_LOW_MASK) << 4)
                    | ((z & POSITION_LOW_MASK) << 8)
                    | ((u & 1) << 12)
                    | ((v & 1) << 13);

            MemoryUtil.memPutInt(ptr + 16, encodeLight(vertex.light) | (lowBits << 16));

            return ptr + STRIDE;
        };
    }

    private static int encodePosition(float value) {
        int encoded = Math.round((MODEL_ORIGIN + value) * MODEL_SCALE_INV);

        // Clamp to the representable range instead of wrapping around
        return Math.min(Math.max(encoded, 0), POSITION_MAX_VALUE - 1);
    }

    /**
     * Decodes a full 20-bit position value as produced by the encoder (upper 16 bits and the 4 low bits combined).
     */
    public static float decodePosition(int value) {
        return (((float) value) / MODEL_SCALE_INV) - MODEL_ORIGIN;
    }

    private static int encodeTexture(float value) {
        int encoded = Math.round(value * TEXTURE_MAX_VALUE);

        return Math.min(Math.max(encoded, 0), TEXTURE_MAX_ENCODED);
    }

    private static int encodeLight(int light) {
        int block = Math.min(light & 0xFFFF, 0xFF);
        int sky = Math.min((light >>> 16) & 0xFFFF, 0xFF);

        return block | (sky << 8);
    }
}
