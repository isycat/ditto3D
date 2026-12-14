#version 300 es
precision highp float;
precision highp int;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aOctNormal;
layout(location = 2) in vec4 aColor;
layout(location = 3) in vec2 aUv0;

uniform mat4 uViewProj;

out vec3 vWorldPos;
out vec3 vVertNormal;
out vec3 vColor;
out vec2 vUv;

// Y-fold octahedral decoding matching `zig/math.zig::packOctahedral` and `moonshine.render.MeshData`.
vec3 decodeOct(vec2 e) {
    float ny = 1.0 - abs(e.x) - abs(e.y);
    vec2 xz = e;
    if (ny < 0.0) {
        vec2 s = vec2(xz.x >= 0.0 ? 1.0 : -1.0, xz.y >= 0.0 ? 1.0 : -1.0);
        xz = (1.0 - abs(xz.yx)) * s;
    }
    vec3 n = vec3(xz.x, ny, xz.y);
    float len = length(n);
    return len > 1e-5 ? n / len : vec3(0.0, 1.0, 0.0);
}

void main() {
    vWorldPos = aPos;
    vVertNormal = decodeOct(aOctNormal);
    vColor = aColor.rgb;
    vUv = aUv0;
    vec4 clip = uViewProj * vec4(aPos, 1.0);

    gl_Position = clip;
}
