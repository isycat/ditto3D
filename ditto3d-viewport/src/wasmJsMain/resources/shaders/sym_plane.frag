#version 300 es
precision highp float;
precision highp int;
in vec3 vNormal;
in vec2 vPlaneUv;
in vec4 vColor;
uniform vec3 uCameraViewDir;
out vec4 fragColor;
void main() {
    float r = length(vPlaneUv);
    float edgeFade = smoothstep(1.0, 0.28, r);
    if (edgeFade < 0.004) discard;
    float ndv = abs(dot(normalize(vNormal), normalize(uCameraViewDir)));
    float fresnel = pow(1.0 - clamp(ndv, 0.0, 1.0), 2.1);
    float bandA = smoothstep(0.62, 0.96, sin((vPlaneUv.x * 2.2 + vPlaneUv.y * 1.7) * 3.14159) * 0.5 + 0.5);
    float bandB = smoothstep(0.84, 0.99, sin((vPlaneUv.x * 4.8 + vPlaneUv.y * 3.6 + 0.7) * 3.14159) * 0.5 + 0.5);
    float sheen = bandA * 0.18 + bandB * 0.20;
    float spine = exp(-min(abs(vPlaneUv.x), abs(vPlaneUv.y)) * 22.0) * 0.12;
    vec3 mirrorTint = mix(vColor.rgb, vec3(0.90, 0.95, 1.0), clamp(fresnel * 0.55 + sheen * 0.95, 0.0, 0.85));
    float alpha = (vColor.a + fresnel * 0.14 + sheen * 0.18 + spine) * edgeFade;
    fragColor = vec4(mirrorTint, clamp(alpha, 0.0, 0.55));
}
