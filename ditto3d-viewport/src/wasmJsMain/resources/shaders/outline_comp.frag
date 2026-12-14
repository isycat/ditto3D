#version 300 es
precision highp float;
precision highp int;
in vec2 vUv;
uniform sampler2D uMaskTex;
uniform vec2 uTexelSize;
uniform vec3 uOutlineColor;
out vec4 fragColor;

float diag4(float radius) {
    vec2 d = uTexelSize * radius;
    float a = max(texture(uMaskTex, vUv + d).r, texture(uMaskTex, vUv - d).r);
    float b = max(texture(uMaskTex, vUv + vec2(d.x, -d.y)).r, texture(uMaskTex, vUv + vec2(-d.x, d.y)).r);
    return max(a, b);
}

void main() {
    if (texture(uMaskTex, vUv).r > 0.5) discard;
    float inner = diag4(0.75);
    if (inner > 0.20) {
        fragColor = vec4(uOutlineColor, 0.95);
        return;
    }
    float outer = diag4(1.65);
    if (outer <= 0.10) discard;
    fragColor = vec4(uOutlineColor, 0.45);
}
