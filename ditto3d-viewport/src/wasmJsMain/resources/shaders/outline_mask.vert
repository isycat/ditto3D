#version 300 es
precision highp float;
precision highp int;
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
void main() {
    vec4 clip = uViewProj * vec4(aPos, 1.0);

    gl_Position = clip;
}
