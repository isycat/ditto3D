#version 300 es
precision highp float;
precision highp int;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aPlaneUv;
layout(location = 3) in vec4 aColor;
uniform mat4 uViewProj;
out vec3 vNormal;
out vec2 vPlaneUv;
out vec4 vColor;
void main() {
    vNormal = aNormal;
    vPlaneUv = aPlaneUv;
    vColor = aColor;
    vec4 clip = uViewProj * vec4(aPos, 1.0);

    gl_Position = clip;
}
