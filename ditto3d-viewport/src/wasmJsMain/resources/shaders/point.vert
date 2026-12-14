#version 300 es
precision highp float;
precision highp int;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aCorner;
layout(location = 2) in vec4 aColor;
layout(location = 3) in float aSize;
uniform mat4 uViewProj;
uniform vec2 uViewportSize;
out vec2 vCorner;
out vec4 vColor;
void main() {
    vCorner = aCorner;
    vColor = aColor;
    vec4 clip = uViewProj * vec4(aPos, 1.0);

    clip.z -= 0.00004 * clip.w;
    vec2 pxToNdc = 2.0 / max(uViewportSize, vec2(1.0));
    clip.xy += aCorner * (aSize * 0.5) * pxToNdc * clip.w;
    gl_Position = clip;
}
