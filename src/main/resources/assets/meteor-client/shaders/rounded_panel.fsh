#version 330
#extension GL_ARB_separate_shader_objects : require

layout (location = 0) in vec2 v_TexCoord;
layout (location = 1) in vec4 v_Color;
layout (location = 0) out vec4 color;

void main() {
    // Stretch the line/point at the center of the field, not the corner radius.
    float distance = length(v_TexCoord) - 1.0;
    float pixel = clamp(fwidth(distance), 0.0001, 1.0);
    color = vec4(v_Color.rgb, v_Color.a * (1.0 - smoothstep(-pixel, 0.0, distance)));
}
