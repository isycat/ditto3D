#version 300 es
precision highp float;
precision highp int;
in vec2 vUv;
uniform sampler2D uEmissiveTex;
uniform int uHasEmissive;
uniform vec2 uUdimGrid;
out vec4 fragColor;
void main() {
    if (uHasEmissive == 0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
    vec2 uv = vec2(vUv.x / uUdimGrid.x, 1.0 - (vUv.y / uUdimGrid.y));
    vec3 emSrgb = texture(uEmissiveTex, uv).rgb;
    vec3 emLin = pow(max(emSrgb, vec3(0.0)), vec3(2.2));
    float lum = dot(emLin, vec3(0.2126, 0.7152, 0.0722));
    float soft = smoothstep(0.04, 0.25, lum);
    fragColor = vec4(emLin * soft * 1.45, 1.0);
}
