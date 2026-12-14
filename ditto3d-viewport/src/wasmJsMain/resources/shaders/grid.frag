#version 300 es
precision highp float;
precision highp int;
in vec2 vNdc;

uniform vec3 uEye;
uniform vec3 uFwd;
uniform vec3 uRight;
uniform vec3 uUp;
uniform vec2 uHalfSize;
uniform int uOrtho;
uniform float uDistance;
uniform float uMinorStep;
uniform float uFadeRadius;
uniform vec2 uCenterXZ;
uniform mat4 uViewProj;
uniform vec3 uLineColor;
uniform vec3 uAxisXColor;
uniform vec3 uAxisZColor;

out vec4 fragColor;

float gridRingAlpha(vec2 pos, vec2 fw, float stepSize, float ringFade) {
    float maxFw = max(fw.x, fw.y);
    float aa = clamp(1.0 - (maxFw / stepSize - 0.14) / 0.36, 0.0, 1.0);
    if (aa <= 0.001) return 0.0;
    float majorStep = stepSize * 5.0;
    vec2 minorDist = abs(fract(pos / stepSize + 0.5) - 0.5) * stepSize;
    vec2 majorDist = abs(fract(pos / majorStep + 0.5) - 0.5) * majorStep;
    float covMinor = clamp(max(1.0 - minorDist.x / (fw.x * 1.15), 1.0 - minorDist.y / (fw.y * 1.15)), 0.0, 1.0);
    float covMajor = clamp(max(1.0 - majorDist.x / (fw.x * 1.35), 1.0 - majorDist.y / (fw.y * 1.35)), 0.0, 1.0);
    float aMinor = covMinor * 0.16 * aa * ringFade;
    float aMajor = covMajor * 0.32 * aa * ringFade;
    return max(aMinor, aMajor);
}

void main() {
    vec2 s = vNdc * uHalfSize;
    vec3 ro = uOrtho != 0 ? (uEye + uRight * (s.x * uDistance) + uUp * (s.y * uDistance)) : uEye;
    vec3 rd = uOrtho != 0 ? uFwd : (uFwd + uRight * s.x + uUp * s.y);
    if (abs(rd.y) < 1e-5) discard;
    float t = -ro.y / rd.y;
    if (t <= 0.0) discard;

    vec3 worldPos = ro + rd * t;
    vec4 clip = uViewProj * vec4(worldPos, 1.0);
    if (clip.w <= 1e-4) discard;
    float ndcZ = clip.z / clip.w;
    gl_FragDepth = clamp(ndcZ * 0.5 + 0.5, 0.0, 1.0);

    vec2 dXZ = worldPos.xz - uCenterXZ;
    float distSq = dot(dXZ, dXZ);
    float r0 = max(uFadeRadius, 1.0);
    float r1 = r0 * 5.0;
    float r2 = r0 * 25.0;
    float f0 = exp(-distSq / (r0 * r0));
    float f1 = exp(-distSq / (r1 * r1));
    float f2 = exp(-distSq / (r2 * r2));
    if (f2 < 0.01) discard;

    vec2 fw = max(fwidth(worldPos.xz), vec2(1e-5));
    float a0 = gridRingAlpha(worldPos.xz, fw, uMinorStep, f0);
    float a1 = gridRingAlpha(worldPos.xz, fw, uMinorStep * 5.0, f1);
    float a2 = gridRingAlpha(worldPos.xz, fw, uMinorStep * 25.0, f2);
    float alpha = max(a0, max(a1, a2));
    vec3 col = uLineColor;

    float covX = clamp(1.0 - abs(worldPos.z) / (fw.y * 1.55), 0.0, 1.0);
    float covZ = clamp(1.0 - abs(worldPos.x) / (fw.x * 1.55), 0.0, 1.0);
    float aX = covX * 0.85 * f2;
    float aZ = covZ * 0.85 * f2;
    if (aX > alpha) { col = uAxisXColor; alpha = aX; }
    if (aZ > alpha) { col = uAxisZColor; alpha = aZ; }
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha);
}
