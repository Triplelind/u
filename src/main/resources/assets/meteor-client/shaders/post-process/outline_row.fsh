#version 330
#extension GL_ARB_separate_shader_objects : require

layout (location = 0) in vec2 v_TexCoord;
layout (location = 0) out float rowOffset;

uniform sampler2D u_Texture;
uniform sampler2D u_ActiveTiles;

layout (std140) uniform OutlineData {
    int width;
    float fillOpacity;
    int shapeMode;
    float glowMultiplier;
    int coreWidth;
} u_Outline;

void main() {
    ivec2 size = textureSize(u_Texture, 0);
    ivec2 pixel = clamp(ivec2(v_TexCoord * vec2(size)), ivec2(0), size - 1);

    // Zero means the entire window is empty. Other values encode the signed pixel offset.
    rowOffset = 0.0;
    // Always write zero in skipped tiles; a nearby active tile may read this row.
    if (texelFetch(u_ActiveTiles, pixel / OUTLINE_TILE_SIZE, 0).r == 0.0) return;
    if (texelFetch(u_Texture, pixel, 0).a != 0.0) {
        rowOffset = 128.0 / 255.0;
        return;
    }

    for (int offset = 1; offset <= u_Outline.width; offset++) {
        // Prefer the left hit on ties, as the original left-to-right search did.
        if (pixel.x - offset >= 0 && texelFetch(u_Texture, pixel - ivec2(offset, 0), 0).a != 0.0) {
            rowOffset = float(128 - offset) / 255.0;
            return;
        }
        if (pixel.x + offset < size.x && texelFetch(u_Texture, pixel + ivec2(offset, 0), 0).a != 0.0) {
            rowOffset = float(128 + offset) / 255.0;
            return;
        }
    }
}
