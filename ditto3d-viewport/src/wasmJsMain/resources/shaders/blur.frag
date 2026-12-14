#version 300 es
precision highp float;
precision highp int;
in vec2 vUv;
uniform sampler2D uSourceTex;
uniform vec2 uStep;
out vec4 fragColor;
void main() {
    vec3 sum = texture(uSourceTex, vUv).rgb * 0.22702703;
    sum += texture(uSourceTex, vUv + uStep * 1.3846154).rgb * 0.31621622;
    sum += texture(uSourceTex, vUv - uStep * 1.3846154).rgb * 0.31621622;
    sum += texture(uSourceTex, vUv + uStep * 3.2307692).rgb * 0.07027027;
    sum += texture(uSourceTex, vUv - uStep * 3.2307692).rgb * 0.07027027;
    fragColor = vec4(sum, 1.0);
}
