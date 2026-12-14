#version 300 es
precision highp float;
precision highp int;
layout(location = 0) in vec3 aPos;
layout(location = 3) in vec2 aUv;
uniform mat4 uViewProj;
out vec2 vUv;
void main() {
    vUv = aUv;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
