#version 300 es
precision highp float;
precision highp int;
in vec2 vUv;
uniform vec3 uTopColor;
uniform vec3 uBottomColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(mix(uTopColor, uBottomColor, clamp(vUv.y, 0.0, 1.0)), 1.0);
}
