#version 330
#extension GL_ARB_separate_shader_objects : require

layout (location = 0) in vec2 v_TexCoord;
layout (location = 0) out float activeTile;

uniform sampler2D u_Texture;

layout (std140) uniform OutlineData {
    int width;
    float fillOpacity;
    int shapeMode;
    float glowMultiplier;
    int coreWidth;
} u_Outline;

void main() {
    ivec2 size = textureSize(u_Texture, 0);
    ivec2 tiles = (size + OUTLINE_TILE_SIZE - 1) / OUTLINE_TILE_SIZE;
    ivec2 tile = clamp(ivec2(v_TexCoord * vec2(tiles)), ivec2(0), tiles - 1);
    ivec2 origin = tile * OUTLINE_TILE_SIZE;

    // Include the entire search halo, even for partial tiles on the edge of the frame.
    ivec2 lo = max(ivec2(0), origin - u_Outline.width);
    ivec2 hi = min(size, origin + OUTLINE_TILE_SIZE + u_Outline.width);
    activeTile = 0.0;
    for (int y = lo.y; y < hi.y; y++) {
        for (int x = lo.x; x < hi.x; x++) {
            if (texelFetch(u_Texture, ivec2(x, y), 0).a != 0.0) {
                activeTile = 1.0;
                return;
            }
        }
    }
}
