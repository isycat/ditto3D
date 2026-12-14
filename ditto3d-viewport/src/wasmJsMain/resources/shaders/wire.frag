#version 300 es
precision highp float;
precision highp int;
in vec3 vNormal;
in vec4 vColor;
uniform vec3 uCameraViewDir;
uniform int uCullBackfaces;
out vec4 fragColor;
void main() {
    fragColor = vColor;
}
