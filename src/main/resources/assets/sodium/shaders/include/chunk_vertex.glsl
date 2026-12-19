// The position of the vertex around the model origin
vec3 _vert_position;

// The block texture coordinate of the vertex
vec2 _vert_tex_diffuse_coord;

// The light texture coordinate of the vertex
ivec2 _vert_tex_light_coord;

// The color of the vertex
vec4 _vert_color;

// The index of the draw command which this vertex belongs to
uint _draw_id;

// The material bits for the primitive
uint _material_params;

#ifdef USE_VERTEX_COMPRESSION
// Upper 16 bits of the 20-bit position (xyz), material bits and section index (w)
in uvec4 a_PosId;
in vec4 a_Color;
// Upper 16 bits of the 17-bit block texture coordinates
in uvec2 a_TexCoord;
// Block light (bits 0-7), sky light (bits 8-15) and the low bits of the position and texture coordinates (16-31)
in uint a_LightCoord;

#if !defined(VERT_POS_SCALE)
#error "VERT_POS_SCALE not defined"
#elif !defined(VERT_POS_OFFSET)
#error "VERT_POS_OFFSET not defined"
#elif !defined(VERT_TEX_SCALE)
#error "VERT_TEX_SCALE not defined"
#endif

void _vert_init() {
    uint lowBits = a_LightCoord >> 16u;

    uvec3 position = (a_PosId.xyz << 4u) | (uvec3(lowBits, lowBits >> 4u, lowBits >> 8u) & 0xFu);
    uvec2 texCoord = (a_TexCoord << 1u) | (uvec2(lowBits >> 12u, lowBits >> 13u) & 1u);

    _vert_position = (vec3(position) * VERT_POS_SCALE + VERT_POS_OFFSET);
    _vert_tex_diffuse_coord = (vec2(texCoord) * VERT_TEX_SCALE);
    _vert_tex_light_coord = ivec2(uvec2(a_LightCoord, a_LightCoord >> 8u) & 0xFFu);
    _vert_color = a_Color;

    _draw_id = (a_PosId.w >> 8u) & 0xFFu;
    _material_params = (a_PosId.w >> 0u) & 0xFFu;
}

#else

in vec3 a_PosId;
in vec4 a_Color;
in vec2 a_TexCoord;
in uint a_LightCoord;

void _vert_init() {
    _vert_position = a_PosId;
    _vert_tex_diffuse_coord = a_TexCoord;
    _vert_color = a_Color;

    uint packed_draw_params = (a_LightCoord & 0xFFFFu);
    // Vertex Material
    _material_params = (packed_draw_params) & 0xFFu;

    // Vertex Mesh ID
    _draw_id  = (packed_draw_params >> 8) & 0xFFu;

    // Vertex Light
    _vert_tex_light_coord = ivec2((uvec2((a_LightCoord >> 16) & 0xFFFFu) >> uvec2(0, 8)) & uvec2(0xFFu));
}
#endif
