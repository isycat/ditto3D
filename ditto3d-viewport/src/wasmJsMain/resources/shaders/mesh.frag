#version 300 es
precision highp float;
precision highp int;
in vec3 vWorldPos;
in vec3 vVertNormal;
in vec3 vColor;
in vec2 vUv;

uniform vec3 uCameraViewDir;
uniform vec3 uCameraPos;
uniform float uOpacity;
uniform int uCameraOrtho;
uniform int uShadingMode;
uniform int uChannelSolo;
uniform int uHasBaseColor;
uniform int uHasAorm;
uniform int uHasEmissive;
uniform int uHasNormal;
uniform ivec2 uUdimGrid;
uniform sampler2D uBaseColorTex;
uniform sampler2D uAormTex;
uniform sampler2D uEmissiveTex;
uniform sampler2D uNormalTex;

out vec4 fragColor;

vec3 perturbNormal(vec3 N, vec3 pos, vec2 duv1, vec2 duv2, vec3 mapN) {
    vec3 dp1 = dFdx(pos);
    vec3 dp2 = dFdy(pos);
    vec3 dp2perp = cross(dp2, N);
    vec3 dp1perp = cross(N, dp1);
    vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
    vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
    float invmax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-8);
    mat3 TBN = mat3(T * invmax, B * invmax, N);
    return normalize(TBN * mapN);
}

vec3 srgbToLinear(vec3 c) {
    vec3 lo = c / 12.92;
    vec3 hi = pow((c + 0.055) / 1.055, vec3(2.4));
    return mix(lo, hi, step(vec3(0.04045), c));
}

vec3 linearToSrgb(vec3 c) {
    c = max(c, vec3(0.0));
    vec3 lo = c * 12.92;
    vec3 hi = 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055;
    return mix(lo, hi, step(vec3(0.0031308), c));
}

// Khronos PBR Neutral tone mapper (preserves exact OpenPBR albedo hues with smooth highlight roll-off).
vec3 pbrNeutralToneMap(vec3 color) {
    const float startCompression = 0.8 - 0.04;
    const float desaturation = 0.15;
    float x = min(color.r, min(color.g, color.b));
    float offset = x < 0.08 ? x - 6.25 * x * x : 0.04;
    color -= offset;
    float peak = max(color.r, max(color.g, color.b));
    if (peak < startCompression) return color;
    float d = 1.0 - startCompression;
    float newPeak = 1.0 - d * d / (peak + d - startCompression);
    color *= newPeak / peak;
    float g = 1.0 - 1.0 / (desaturation * (peak - newPeak) + 1.0);
    return mix(color, vec3(newPeak), g);
}

// OpenPBR Surface v1.0 GGX NDF, Smith height-correlated visibility, per-channel F82-tint
// conductor Fresnel, Kulla-Conty/Turquin multi-scatter compensation, and EON diffuse BRDF.
float D_GGX(float ndoth, float a2) {
    float d = (ndoth * a2 - ndoth) * ndoth + 1.0;
    return a2 / (3.14159265 * d * d + 1e-7);
}

float V_SmithGGXCorrelated(float ndotv, float ndotl, float a2) {
    float gv = ndotl * sqrt(ndotv * ndotv * (1.0 - a2) + a2);
    float gl = ndotv * sqrt(ndotl * ndotl * (1.0 - a2) + a2);
    return 0.5 / max(gv + gl, 1e-5);
}

// OpenPBR Surface v1.0 F82-tint Fresnel (Hoffman 2019 / OpenPBR spec sec. 5.2):
// exact Schlick dielectric for metal=0, per-channel F82 grazing dip for conductors.
vec3 F_OpenPbr(float vdotH, vec3 f0, float metal) {
    float mu = clamp(vdotH, 0.0, 1.0);
    float u = 1.0 - mu;
    float u2 = u * u;
    float u5 = u2 * u2 * u;
    vec3 schlick = f0 + (vec3(1.0) - f0) * u5;
    if (metal <= 1e-4) return schlick;
    const float muBar = 1.0 / 7.0;
    const float invDenom = 1.0 / (muBar * pow(1.0 - muBar, 6.0));
    vec3 f82Tint = mix(vec3(0.92), f0, 0.35);
    vec3 fBar = f0 + (vec3(1.0) - f0) * pow(1.0 - muBar, 5.0);
    vec3 b = fBar * (vec3(1.0) - f82Tint) * invDenom;
    vec3 conductor = clamp(schlick - b * mu * (u5 * u), vec3(0.0), vec3(1.0));
    return mix(schlick, conductor, metal);
}

// OpenPBR Surface v1.0 EON (Energy-Preserving Oren-Nayar, Portsmouth & Andersson 2024).
float evalEonDiffuse(float ndotl, float ndotv, float vdotl, float rough) {
    const float invPi = 0.318309886;
    const float c1 = 0.5 - 2.0 / (3.0 * 3.14159265);
    const float c2 = 2.0 / 3.0 - 28.0 / (15.0 * 3.14159265);
    float s = vdotl - ndotl * ndotv;
    float stinv = s > 0.0 ? s / max(max(ndotl, ndotv), 1e-4) : s;
    float af = 1.0 / (1.0 + c1 * rough);
    float fSs = invPi * af * (1.0 + rough * stinv);
    float gL = c1 * (ndotl - ndotl * ndotl) + c2 * rough * (ndotl * ndotl - ndotl * ndotl * ndotl);
    float gV = c1 * (ndotv - ndotv * ndotv) + c2 * rough * (ndotv * ndotv - ndotv * ndotv * ndotv);
    float eAvg = af * (1.0 + (c2 / 3.0) * rough);
    float fMs = invPi * max(0.0, 1.0 - af * (1.0 + rough * gL)) * max(0.0, 1.0 - af * (1.0 + rough * gV)) / max(1.0 - eAvg, 1e-4);
    return max(fSs + fMs * 0.25, 0.0);
}

vec2 envBRDFApprox(float rough, float ndotv) {
    const vec4 c0 = vec4(-1.0, -0.0275, -0.572, 0.022);
    const vec4 c1 = vec4(1.0, 0.0425, 1.04, -0.04);
    vec4 r = rough * c0 + c1;
    float a004 = min(r.x * r.x, exp2(-9.28 * ndotv)) * r.x + r.y;
    return vec2(-1.04, 1.04) * a004 + r.zw;
}

vec3 evalOpenPbrLight(vec3 N, vec3 V, vec3 L, vec3 radiance, vec3 baseLin, float rough, float metal) {
    float ndotl = max(dot(N, L), 0.0);
    if (ndotl <= 1e-5) return vec3(0.0);
    float ndotv = max(dot(N, V), 1e-4);
    vec3 H = normalize(V + L);
    float ndoth = max(dot(N, H), 0.0);
    float vdoth = max(dot(V, H), 0.0);
    float r = clamp(rough, 0.045, 1.0);
    float a = r * r;
    float a2 = a * a;
    vec3 f0 = mix(vec3(0.04), baseLin, metal);
    vec3 F = F_OpenPbr(vdoth, f0, metal);
    float D = D_GGX(ndoth, a2);
    float Vis = V_SmithGGXCorrelated(ndotv, ndotl, a2);
    // OpenPBR / Turquin multi-scatter compensation from single-scatter directional albedo.
    vec2 abV = envBRDFApprox(r, ndotv);
    vec2 abL = envBRDFApprox(r, ndotl);
    float eSs = clamp(abV.x + abV.y, 0.08, 1.0);
    vec3 multiScatter = 1.0 + f0 * (1.0 / eSs - 1.0);
    vec3 spec = (D * Vis) * F * multiScatter;
    // OpenPBR directional-albedo specular-diffuse energy coupling + EON diffuse lobe.
    vec3 eSpecV = clamp(f0 * abV.x + vec3(abV.y), vec3(0.0), vec3(1.0));
    vec3 eSpecL = clamp(f0 * abL.x + vec3(abL.y), vec3(0.0), vec3(1.0));
    vec3 kd = (vec3(1.0) - max(eSpecV, eSpecL)) * (1.0 - metal);
    vec3 diff = kd * baseLin * evalEonDiffuse(ndotl, ndotv, dot(V, L), r);
    return (diff + spec) * radiance * ndotl;
}

const vec3 STUDIO_SOFT1_DIR = vec3(0.5517, 0.7222, 0.4213);
const vec3 STUDIO_SOFT2_DIR = vec3(-0.7014, 0.3808, -0.6012);
const vec3 KEY_LIGHT_DIR = vec3(0.5767, 0.6596, 0.4797);
const vec3 FILL_LIGHT_DIR = vec3(-0.6801, 0.2800, -0.6781);
const vec3 RIM_LIGHT_DIR = vec3(-0.1800, 0.5200, -0.8350);

vec3 evalStudioDome(vec3 dir) {
    float y = clamp(dir.y * 0.5 + 0.5, 0.0, 1.0);
    vec3 ground = vec3(0.04, 0.042, 0.048);
    vec3 horizon = vec3(0.28, 0.29, 0.32);
    vec3 zenith = vec3(0.56, 0.58, 0.64);
    float sy = smoothstep(0.0, 1.0, y);
    float horizGlow = exp(-dir.y * dir.y * 5.0);
    return mix(ground, zenith, sy) + (horizon - 0.5 * (ground + zenith)) * horizGlow;
}

vec3 evalStudioIrradiance(vec3 n) {
    vec3 env = evalStudioDome(n);
    float s1 = max(dot(n, STUDIO_SOFT1_DIR), 0.0);
    float s2 = max(dot(n, STUDIO_SOFT2_DIR), 0.0);
    return env + vec3(0.95, 0.94, 0.92) * (s1 * 0.062) + vec3(0.45, 0.49, 0.58) * (s2 * 0.041);
}

vec3 evalStudioIbl(vec3 dir, vec3 n, float rough) {
    vec3 env = evalStudioDome(dir);
    // Studio overhead + side softboxes filtered by GGX roughness; at rough=1 converges strictly to irradiance(n).
    float invR = clamp(1.0 - rough, 0.0, 1.0);
    float softFade = invR * invR;
    float lobePow = mix(1.5, 48.0, softFade);
    float soft1 = pow(max(dot(dir, STUDIO_SOFT1_DIR), 0.0), lobePow);
    float soft2 = pow(max(dot(dir, STUDIO_SOFT2_DIR), 0.0), max(1.0, lobePow * 0.5));
    vec3 specEnv = env + vec3(0.95, 0.94, 0.92) * (soft1 * 1.35 * softFade)
                       + vec3(0.45, 0.49, 0.58) * (soft2 * 0.65 * softFade);
    return mix(evalStudioIrradiance(n), specEnv, invR);
}

vec3 evalViewSpaceMatcap(vec3 n, vec3 viewDir, vec3 baseLin) {
    vec3 worldUp = abs(viewDir.y) > 0.98 ? vec3(0.0, 0.0, 1.0) : vec3(0.0, 1.0, 0.0);
    vec3 camRight = normalize(cross(worldUp, viewDir));
    vec3 camUp = cross(viewDir, camRight);
    vec3 vn = normalize(vec3(dot(n, camRight), dot(n, camUp), max(dot(n, viewDir), 0.0)));
    float key = max(dot(vn, normalize(vec3(-0.35, 0.55, 0.76))), 0.0);
    float fill = max(dot(vn, normalize(vec3(0.65, -0.25, 0.71))), 0.0);
    float rim = pow(clamp(1.0 - vn.z, 0.0, 1.0), 2.5);
    float spec = pow(max(dot(vn, normalize(vec3(-0.22, 0.42, 0.88))), 0.0), 28.0);
    vec3 diffuseLight = vec3(0.24) + vec3(0.88, 0.87, 0.86) * key + vec3(0.26, 0.28, 0.32) * fill;
    vec3 hdr = baseLin * diffuseLight + vec3(0.18) * spec + baseLin * rim * 0.32;
    return linearToSrgb(pbrNeutralToneMap(hdr));
}

void main() {
    float vertNormLen = length(vVertNormal);
    vec3 n;
    if (vertNormLen > 0.2) {
        n = vVertNormal / vertNormLen;
    } else {
        // clip.y is flipped in MESH_VERT, so dFdy is negated relative to standard OpenGL screen space.
        vec3 faceN = cross(dFdx(vWorldPos), dFdy(vWorldPos));
        float faceLen = length(faceN);
        n = faceLen > 1e-8 ? faceN / faceLen : vec3(0.0, 1.0, 0.0);
    }
    vec3 viewDir = uCameraOrtho != 0 ? normalize(uCameraViewDir) : normalize(uCameraPos - vWorldPos);
    // clip.y is negated in MESH_VERT (odd reflection), so true back-faces have gl_FrontFacing == true.
    // Only flip n for genuine back-faces pointing away from the camera (e.g. undersides of open sheets),
    // NEVER grazing silhouette back-face slivers of closed meshes (where dot(n, viewDir) ~ 0) or they
    // would flip into the key light and create bright 1px dots along dark silhouettes!
    float rawNdotV = dot(n, viewDir);
    if (!gl_FrontFacing && rawNdotV < -0.25) {
        n = -n;
        rawNdotV = -rawNdotV;
    }
    float ndotv = max(0.0, rawNdotV);

    vec3 base = vColor;
    if (base.r > 0.98 && base.g > 0.98 && base.b > 0.98) {
        base = vec3(0.71, 0.72, 0.74);
    }
    float ao = 1.0;
    float rough = 0.48;
    float metal = 0.0;
    vec3 emissive = vec3(0.0);

    vec2 uvFlipped = vec2(vUv.x, 1.0 - vUv.y);
    bool multiTile = uUdimGrid.x > 1 || uUdimGrid.y > 1;
    vec2 uv = uvFlipped;
    vec2 duv1 = vec2(0.0);
    vec2 duv2 = vec2(0.0);
    vec2 gradX = vec2(0.0);
    vec2 gradY = vec2(0.0);
    if (multiTile || uHasNormal != 0) {
        duv1 = dFdx(uvFlipped);
        duv2 = dFdy(uvFlipped);
    }
    if (multiTile) {
        vec2 gridF = vec2(float(uUdimGrid.x), float(uUdimGrid.y));
        vec2 tile = clamp(floor(vUv), vec2(0.0), gridF - vec2(1.0));
        vec2 localUv = clamp(vUv - tile, vec2(0.0005), vec2(0.9995));
        uv = vec2((tile.x + localUv.x) / gridF.x, 1.0 - (tile.y + localUv.y) / gridF.y);
        gradX = duv1 / gridF;
        gradY = duv2 / gridF;
    }
    if (uHasBaseColor != 0) {
        base = multiTile ? textureGrad(uBaseColorTex, uv, gradX, gradY).rgb : texture(uBaseColorTex, uv).rgb;
    }
    if (uHasAorm != 0) {
        vec3 aorm = multiTile ? textureGrad(uAormTex, uv, gradX, gradY).rgb : texture(uAormTex, uv).rgb;
        ao = aorm.r;
        rough = aorm.g;
        metal = aorm.b;
    }
    if (uHasEmissive != 0) {
        emissive = multiTile ? textureGrad(uEmissiveTex, uv, gradX, gradY).rgb : texture(uEmissiveTex, uv).rgb;
    }
    if (uHasNormal != 0) {
        vec3 mapN = (multiTile ? textureGrad(uNormalTex, uv, gradX, gradY).rgb : texture(uNormalTex, uv).rgb) * 2.0 - 1.0;
        if (dot(mapN.xy, mapN.xy) > 1e-4) {
            n = perturbNormal(n, vWorldPos, duv1, duv2, mapN);
            ndotv = max(0.0, dot(n, viewDir));
        }
    }

    if (uChannelSolo == 1) { fragColor = vec4(base, 1.0); return; }
    if (uChannelSolo == 2) { fragColor = vec4(n * 0.5 + 0.5, 1.0); return; }
    if (uChannelSolo == 3) { fragColor = vec4(vec3(rough), 1.0); return; }
    if (uChannelSolo == 4) { fragColor = vec4(vec3(metal), 1.0); return; }
    if (uChannelSolo == 5) { fragColor = vec4(vec3(ao), 1.0); return; }
    if (uChannelSolo == 6) { fragColor = vec4(emissive, 1.0); return; }

    vec3 baseLin = srgbToLinear(base);
    float texAlpha = uHasBaseColor != 0 ? (multiTile ? textureGrad(uBaseColorTex, uv, gradX, gradY).a : texture(uBaseColorTex, uv).a) : 1.0;
    if (uShadingMode == 1) {
        vec3 matcapLit = evalViewSpaceMatcap(n, viewDir, baseLin);
        fragColor = vec4(clamp(matcapLit, 0.0, 1.0), texAlpha * uOpacity);
        return;
    }
    vec3 emLin = srgbToLinear(emissive);
    if (uShadingMode == 4) {
        // Soft low-glare Sculpt Clay lighting: camera-attached overhead key + cool wrap fill + subtle rim.
        vec3 worldUp = abs(viewDir.y) > 0.98 ? vec3(0.0, 0.0, 1.0) : vec3(0.0, 1.0, 0.0);
        vec3 camRight = normalize(cross(worldUp, viewDir));
        vec3 camUp = cross(viewDir, camRight);
        vec3 vn = normalize(vec3(dot(n, camRight), dot(n, camUp), dot(n, viewDir)));
        float key = max(dot(vn, normalize(vec3(-0.28, 0.62, 0.73))), 0.0);
        float fill = max(dot(vn, normalize(vec3(0.58, -0.30, 0.76))), 0.0);
        float wrap = clamp(vn.z * 0.5 + 0.5, 0.0, 1.0);
        float spec = pow(max(dot(vn, normalize(vec3(-0.18, 0.44, 0.88))), 0.0), 14.0);
        float rim = pow(clamp(1.0 - max(vn.z, 0.0), 0.0, 1.0), 3.0);
        vec3 clayLight = vec3(0.16, 0.165, 0.18) + vec3(0.76, 0.75, 0.73) * key
            + vec3(0.22, 0.24, 0.28) * fill + vec3(0.10) * wrap;
        vec3 hdrClay = baseLin * clayLight * (0.35 + 0.65 * ao) + vec3(0.075) * spec + baseLin * rim * 0.16 + emLin * 2.4;
        fragColor = vec4(clamp(linearToSrgb(pbrNeutralToneMap(hdrClay)), 0.0, 1.0), texAlpha * uOpacity);
        return;
    }
    if (uShadingMode == 5) {
        // Clean, simplistic Edit-mode solid shading: neutral headlight + soft hemisphere bounce, zero glare.
        float hemi = clamp(n.y * 0.5 + 0.5, 0.0, 1.0);
        float head = clamp(dot(n, viewDir), 0.0, 1.0);
        vec3 simpleLight = mix(vec3(0.28, 0.29, 0.32), vec3(0.54, 0.55, 0.58), hemi) + vec3(0.44) * head;
        vec3 hdrSimple = baseLin * simpleLight * (0.45 + 0.55 * ao) + emLin * 2.4;
        fragColor = vec4(clamp(linearToSrgb(pbrNeutralToneMap(hdrSimple)), 0.0, 1.0), texAlpha * uOpacity);
        return;
    }
    vec3 direct = evalOpenPbrLight(n, viewDir, KEY_LIGHT_DIR, vec3(2.45, 2.42, 2.38), baseLin, rough, metal)
                + evalOpenPbrLight(n, viewDir, FILL_LIGHT_DIR, vec3(0.78, 0.82, 0.90), baseLin, rough, metal)
                + evalOpenPbrLight(n, viewDir, RIM_LIGHT_DIR, vec3(0.52, 0.55, 0.62), baseLin, rough, metal);

    // OpenPBR split-sum studio IBL using Karis GGX envBRDF + roughness-weighted dominant reflection
    // direction so 100% rough dielectrics stay genuinely matte with zero fake grazing glare.
    float rClamped = clamp(rough, 0.045, 1.0);
    vec3 f0 = mix(vec3(0.04), baseLin, metal);
    vec2 envAb = envBRDFApprox(rClamped, ndotv);
    vec3 specBrdf = max(f0 * envAb.x + vec3(envAb.y), vec3(0.0));
    vec3 kd_ibl = max(vec3(1.0) - specBrdf, vec3(0.0)) * (1.0 - metal);
    vec3 irrad = evalStudioIrradiance(n);
    vec3 reflDir = reflect(-viewDir, n);
    float smoothness = clamp(1.0 - rClamped, 0.0, 1.0);
    vec3 specDir = normalize(mix(n, reflDir, smoothness * (sqrt(smoothness) + rClamped)));
    vec3 prefilt = evalStudioIbl(specDir, n, rClamped);
    float specOcc = clamp(pow(ndotv + ao, exp2(-16.0 * rClamped - 1.0)) - 1.0 + ao, 0.0, 1.0);
    vec3 ibl = kd_ibl * baseLin * irrad * ao + specBrdf * prefilt * specOcc;

    vec3 hdr = direct * (0.25 + 0.75 * ao) + ibl + emLin * 2.4;
    vec3 lit = linearToSrgb(pbrNeutralToneMap(hdr));
    float xrayFresnel = pow(1.0 - ndotv, 2.2);
    float xrayAlpha = mix(0.28, 0.62, xrayFresnel);
    float alpha = uShadingMode == 3 ? xrayAlpha * texAlpha : texAlpha;
    fragColor = vec4(clamp(lit, 0.0, 1.0), alpha * uOpacity);
}
