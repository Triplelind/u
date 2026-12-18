#version 330
#extension GL_ARB_separate_shader_objects : require

layout (location = 0) in vec2 v_TexCoord;
layout (location = 1) in vec2 v_OneTexel;

uniform sampler2D u_Texture;
#ifdef ROW_OFFSETS
uniform sampler2D u_RowOffsets;
uniform sampler2D u_ActiveTiles;
#endif

layout (std140) uniform OutlineData {
    int width;
    float fillOpacity;
    int shapeMode;
    float glowMultiplier;
    int coreWidth;
} u_Outline;

layout (location = 0) out vec4 color;

void main() {
#ifdef DISTANCE_FIELD
    ivec2 size = textureSize(u_Texture, 0);
    ivec2 pixel = clamp(ivec2(v_TexCoord * vec2(size)), ivec2(0), size - 1);
#endif
#ifdef ROW_OFFSETS
    if (texelFetch(u_ActiveTiles, pixel / OUTLINE_TILE_SIZE, 0).r == 0.0) discard;
#endif
    vec4 center = texture(u_Texture, v_TexCoord);

    if (center.a != 0.0) {
        if (u_Outline.shapeMode == 0) discard;
        center = vec4(center.rgb, center.a * u_Outline.fillOpacity);
    }
    else {
        if (u_Outline.shapeMode == 1) discard;

#ifdef DISTANCE_FIELD
        // The independent mask encodes the inside sign. Only exterior pixels need a distance.
        int width = u_Outline.width;
        float featherLimit = float(width) + 0.5;
        float nearestSq = featherLimit * featherLimit;
        vec4 nearest = vec4(0.0);
        ivec2 lo = max(ivec2(-width), -pixel);
        ivec2 hi = min(ivec2(width), size - 1 - pixel);

#ifdef ROW_OFFSETS
        // For each row, its closest horizontal hit also minimizes the full distance in that row.
        ivec2 nearestPixel = pixel;
        for (int y = lo.y; y <= hi.y; y++) {
            int encoded = int(round(texelFetch(u_RowOffsets, pixel + ivec2(0, y), 0).r * 255.0));
            if (encoded == 0) continue;
            int x = encoded - 128;
            float candidateSq = float(x * x + y * y);
            if (candidateSq >= nearestSq || candidateSq == 0.0) continue;
            nearestSq = candidateSq;
            nearestPixel = pixel + ivec2(x, y);
        }
        if (all(equal(nearestPixel, pixel))) discard;
        nearest = texelFetch(u_Texture, nearestPixel, 0);
#else
        for (int y = lo.y; y <= hi.y; y++) {
            for (int x = lo.x; x <= hi.x; x++) {
                float candidateSq = float(x * x + y * y);
                if (candidateSq >= nearestSq || candidateSq == 0.0) continue;
                vec4 sampleColor = texelFetch(u_Texture, pixel + ivec2(x, y), 0);
                if (sampleColor.a == 0.0) continue;
                nearestSq = candidateSq;
                nearest = sampleColor;
            }
        }

#endif

        if (nearest.a == 0.0) discard;
        float distance = sqrt(nearestSq);
#ifdef SOFT_GLOW
        float core = 1.0 - smoothstep(float(u_Outline.coreWidth), float(u_Outline.coreWidth) + 1.0, distance);
        float haloRange = float(max(width - u_Outline.coreWidth, 1));
        float t = clamp((distance - float(u_Outline.coreWidth)) / haloRange, 0.0, 1.0);
        float fade = 1.0 - smoothstep(0.0, 1.0, t);
        float strength = (1.0 - exp(-max(u_Outline.glowMultiplier, 0.0) * 0.35)) * 0.65;
        center = vec4(nearest.rgb, nearest.a * max(core, fade * fade * strength));
#else
        float feather = 1.0 - smoothstep(float(width) - 0.5, featherLimit, distance);
        float glow = clamp((1.0 - nearestSq / (featherLimit * featherLimit)) * u_Outline.glowMultiplier, 0.0, 1.0);
        center = vec4(nearest.rgb, nearest.a * feather * glow);
#endif
#else
        float dist = u_Outline.width * u_Outline.width * 4.0;

        for (int x = -u_Outline.width; x <= u_Outline.width; x++) {
            for (int y = -u_Outline.width; y <= u_Outline.width; y++) {
                vec4 offset = texture(u_Texture, v_TexCoord + v_OneTexel * vec2(x, y));

                if (offset.a != 0) {
                    float ndist = x * x + y * y - 1.0;
                    if (ndist < dist) {
                        dist = ndist;
                        center = offset;
                    }
                }
            }
        }

        float minDist = u_Outline.width * u_Outline.width;

        if (dist > minDist) center.a = 0.0;
        else center.a *= clamp((1.0 - (dist / minDist)) * u_Outline.glowMultiplier, 0.0, 1.0);
#endif
    }

    color = center;
}
