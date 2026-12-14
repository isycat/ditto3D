#version 300 es
precision highp float;
precision highp int;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aColor;
uniform mat4 uViewProj;
out vec4 vColor;
void main() {
    vColor = aColor;
    vec4 clip = uViewProj * vec4(aPos, 1.0);

    clip.z -= 0.00012 * clip.w;
    gl_Position = clip;
}
