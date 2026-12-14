#version 300 es
precision highp float;
precision highp int;
in vec2 vCorner;
in vec4 vColor;
out vec4 fragColor;
void main() {
    float r = length(vCorner);
    if (r > 1.0) discard;
    float edge = smoothstep(1.0, 0.68, r);
    float border = smoothstep(0.60, 0.88, r);
    vec3 rgb = mix(vColor.rgb, vColor.rgb * 0.25, border * 0.65);
    fragColor = vec4(rgb, vColor.a * edge);
}
