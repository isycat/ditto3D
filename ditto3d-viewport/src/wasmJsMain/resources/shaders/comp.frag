#version 300 es
precision highp float;
precision highp int;
in vec2 vUv;
uniform sampler2D uBloomTex;
uniform float uIntensity;
out vec4 fragColor;
void main() {
    vec3 bloomLin = texture(uBloomTex, vUv).rgb * uIntensity;
    vec3 mapped = bloomLin / (vec3(1.0) + bloomLin);
    vec3 srgb = pow(max(mapped, vec3(0.0)), vec3(1.0 / 2.2));
    fragColor = vec4(srgb, 1.0);
}
