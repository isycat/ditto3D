struct Params {
    uCameraViewDir: vec3<f32>,
    uCameraPos: vec3<f32>,
    uOpacity: f32,
    uCameraOrtho: i32,
    uShadingMode: i32,
    uChannelSolo: i32,
    uHasBaseColor: i32,
    uHasAorm: i32,
    uHasEmissive: i32,
    uHasNormal: i32,
    uHasOpenPbr: i32,
    uUdimGrid: vec2<i32>,
    uDisplacementScale: f32,
}

struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
}

const STUDIO_SOFT1_DIR: vec3<f32> = vec3<f32>(0.5517, 0.7222, 0.4213);
const STUDIO_SOFT2_DIR: vec3<f32> = vec3<f32>(-0.7014, 0.3808, -0.6012);
const KEY_LIGHT_DIR: vec3<f32> = vec3<f32>(0.5767, 0.6596, 0.4797);
const FILL_LIGHT_DIR: vec3<f32> = vec3<f32>(-0.6801, 0.28, -0.6781);
const RIM_LIGHT_DIR: vec3<f32> = vec3<f32>(-0.18, 0.52, -0.835);

@group(0) @binding(1) var<uniform> global: Params;
@group(0) @binding(2) var uBaseColorTexImage: texture_2d<f32>;
@group(0) @binding(3) var uAormTexImage: texture_2d<f32>;
@group(0) @binding(4) var uEmissiveTexImage: texture_2d<f32>;
@group(0) @binding(5) var uNormalTexImage: texture_2d<f32>;
@group(0) @binding(6) var texSampler: sampler;
@group(0) @binding(7) var uOpenPbrTexImage: texture_2d<f32>;

fn perturbNormal(n: vec3<f32>, dp1: vec3<f32>, dp2: vec3<f32>, duv1: vec2<f32>, duv2: vec2<f32>, mapN: vec3<f32>) -> vec3<f32> {
    let dp2perp = cross(dp2, n);
    let dp1perp = cross(n, dp1);
    let t = dp2perp * duv1.x + dp1perp * duv2.x;
    let b = dp2perp * duv1.y + dp1perp * duv2.y;
    let invmax = inverseSqrt(max(dot(t, t), dot(b, b)) + 1e-8);
    let signP = select(1.0, -1.0, dot(n, cross(dp1, dp2)) < 0.0);
    let scale = signP * invmax;
    let tbn = mat3x3<f32>(t * scale, b * scale, n);
    return normalize(tbn * mapN);
}

fn srgbToLinear(c: vec3<f32>) -> vec3<f32> {
    let lo = c / 12.92;
    let hi = pow((c + vec3<f32>(0.055)) / 1.055, vec3<f32>(2.4));
    return mix(lo, hi, step(vec3<f32>(0.04045), c));
}

fn linearToSrgb(cIn: vec3<f32>) -> vec3<f32> {
    let c = max(cIn, vec3<f32>(0.0));
    let lo = c * 12.92;
    let hi = 1.055 * pow(c, vec3<f32>(1.0 / 2.4)) - vec3<f32>(0.055);
    return mix(lo, hi, step(vec3<f32>(0.0031308), c));
}

fn pbrNeutralToneMap(colorIn: vec3<f32>) -> vec3<f32> {
    let startCompression = 0.76;
    let desaturation = 0.15;
    let x = min(colorIn.r, min(colorIn.g, colorIn.b));
    let offset = select(0.04, x - 6.25 * x * x, x < 0.08);
    var color = colorIn - vec3<f32>(offset);
    let peak = max(color.r, max(color.g, color.b));
    if (peak < startCompression) {
        return color;
    }
    let d = 1.0 - startCompression;
    let newPeak = 1.0 - d * d / (peak + d - startCompression);
    color = color * (newPeak / peak);
    let g = 1.0 - 1.0 / (desaturation * (peak - newPeak) + 1.0);
    return mix(color, vec3<f32>(newPeak), g);
}

fn dGgx(ndoth: f32, a2: f32) -> f32 {
    let d = (ndoth * a2 - ndoth) * ndoth + 1.0;
    return a2 / (3.14159265 * d * d + 1e-7);
}

fn vSmithGgxCorrelated(ndotv: f32, ndotl: f32, a2: f32) -> f32 {
    let gv = ndotl * sqrt(ndotv * ndotv * (1.0 - a2) + a2);
    let gl = ndotv * sqrt(ndotl * ndotl * (1.0 - a2) + a2);
    return 0.5 / max(gv + gl, 1e-5);
}

fn fOpenPbr(vdoth: f32, f0: vec3<f32>, metal: f32) -> vec3<f32> {
    let mu = clamp(vdoth, 0.0, 1.0);
    let u = 1.0 - mu;
    let u2 = u * u;
    let u5 = u2 * u2 * u;
    let schlick = f0 + (vec3<f32>(1.0) - f0) * u5;
    if (metal <= 1e-4) {
        return schlick;
    }
    let muBar = 1.0 / 7.0;
    let invDenom = 1.0 / (muBar * pow(1.0 - muBar, 6.0));
    let f82Tint = mix(vec3<f32>(0.92), f0, 0.35);
    let fBar = f0 + (vec3<f32>(1.0) - f0) * pow(1.0 - muBar, 5.0);
    let b = fBar * (vec3<f32>(1.0) - f82Tint) * invDenom;
    let conductor = clamp(schlick - b * mu * (u5 * u), vec3<f32>(0.0), vec3<f32>(1.0));
    return mix(schlick, conductor, metal);
}

fn evalEonDiffuse(ndotl: f32, ndotv: f32, vdotl: f32, rough: f32) -> f32 {
    let invPi = 0.318309886;
    let c1 = 0.5 - 2.0 / (3.0 * 3.14159265);
    let c2 = 2.0 / 3.0 - 28.0 / (15.0 * 3.14159265);
    let s = vdotl - ndotl * ndotv;
    let stinv = select(s, s / max(max(ndotl, ndotv), 1e-4), s > 0.0);
    let af = 1.0 / (1.0 + c1 * rough);
    let fSs = invPi * af * (1.0 + rough * stinv);
    let gL = c1 * (ndotl - ndotl * ndotl) + c2 * rough * (ndotl * ndotl - ndotl * ndotl * ndotl);
    let gV = c1 * (ndotv - ndotv * ndotv) + c2 * rough * (ndotv * ndotv - ndotv * ndotv * ndotv);
    let eAvg = af * (1.0 + (c2 / 3.0) * rough);
    let fMs = invPi * max(0.0, 1.0 - af * (1.0 + rough * gL))
        * max(0.0, 1.0 - af * (1.0 + rough * gV)) / max(1.0 - eAvg, 1e-4);
    return max(fSs + fMs * 0.25, 0.0);
}

fn envBRDFApprox(rough: f32, ndotv: f32) -> vec2<f32> {
    let c0 = vec4<f32>(-1.0, -0.0275, -0.572, 0.022);
    let c1 = vec4<f32>(1.0, 0.0425, 1.04, -0.04);
    let r = rough * c0 + c1;
    let a004 = min(r.x * r.x, exp2(-9.28 * ndotv)) * r.x + r.y;
    return vec2<f32>(-1.04, 1.04) * a004 + r.zw;
}

fn dCharlie(ndoth: f32, rough: f32) -> f32 {
    let r = clamp(rough, 0.08, 1.0);
    let invR = 1.0 / (r * r);
    let sin2h = max(1.0 - ndoth * ndoth, 0.0078125);
    return (2.0 + invR) * pow(sin2h, invR * 0.5) / (2.0 * 3.14159265);
}

fn vNeubelt(ndotv: f32, ndotl: f32) -> f32 {
    return 1.0 / max(4.0 * (ndotl + ndotv - ndotl * ndotv), 1e-4);
}

// OpenPBR Surface v1.0 layered evaluator matching desktop Vulkan/OpenGL shaders.
fn evalOpenPbrLight(
    n: vec3<f32>,
    v: vec3<f32>,
    l: vec3<f32>,
    radiance: vec3<f32>,
    baseLin: vec3<f32>,
    rough: f32,
    metal: f32,
    coatW: f32,
    coatR: f32,
    fuzzW: f32,
    sssW: f32,
) -> vec3<f32> {
    let rawNdotL = dot(n, l);
    let ndotl = max(rawNdotL, 0.0);
    let ndotv = max(dot(n, v), 1e-4);

    let kR = 0.573333;
    let baseDark = baseLin * (1.0 - kR) / max(vec3<f32>(1.0) - kR * baseLin, vec3<f32>(1e-3));
    let baseUnder = mix(baseLin, baseDark, coatW * 0.85);

    var slab = vec3<f32>(0.0);
    if (ndotl > 1e-5) {
        let h = normalize(v + l);
        let ndoth = max(dot(n, h), 0.0);
        let vdoth = max(dot(v, h), 0.0);
        let r = clamp(rough, 0.045, 1.0);
        let a = r * r;
        let a2 = a * a;
        let f0 = mix(vec3<f32>(0.04), baseUnder, metal);
        let f = fOpenPbr(vdoth, f0, metal);
        let d = dGgx(ndoth, a2);
        let vis = vSmithGgxCorrelated(ndotv, ndotl, a2);
        let abV = envBRDFApprox(r, ndotv);
        let abL = envBRDFApprox(r, ndotl);
        let eSs = clamp(abV.x + abV.y, 0.08, 1.0);
        let multiScatter = vec3<f32>(1.0) + f0 * (1.0 / eSs - 1.0);
        let spec = (d * vis) * f * multiScatter;
        let eSpecV = clamp(f0 * abV.x + vec3<f32>(abV.y), vec3<f32>(0.0), vec3<f32>(1.0));
        let eSpecL = clamp(f0 * abL.x + vec3<f32>(abL.y), vec3<f32>(0.0), vec3<f32>(1.0));
        let kd = (vec3<f32>(1.0) - max(eSpecV, eSpecL)) * (1.0 - metal);
        let eonDiff = kd * baseUnder * evalEonDiffuse(ndotl, ndotv, dot(v, l), r) * ndotl;
        let baseDirect = eonDiff * (1.0 - sssW) + spec * ndotl;

        if (coatW > 1e-4) {
            let cr = clamp(coatR, 0.045, 1.0);
            let ca = cr * cr;
            let ca2 = ca * ca;
            let u = 1.0 - vdoth;
            let u2 = u * u;
            let fCoat = 0.04 + 0.96 * (u2 * u2 * u);
            let coatSpec = dGgx(ndoth, ca2) * vSmithGgxCorrelated(ndotv, ndotl, ca2) * fCoat;
            slab = baseDirect * (1.0 - coatW * fCoat) + vec3<f32>(coatW * coatSpec * ndotl);
        } else {
            slab = baseDirect;
        }

        if (fuzzW > 1e-4) {
            let fuzzCol = mix(vec3<f32>(1.0), baseLin * 0.65 + vec3<f32>(0.35), 0.35);
            let eFuzz = clamp(0.18 + 0.55 * pow(1.0 - ndotv, 2.2), 0.0, 0.85);
            let fuzzBrdf = dCharlie(ndoth, 0.5) * vNeubelt(ndotv, ndotl);
            slab = slab * (1.0 - fuzzW * eFuzz) + fuzzCol * (fuzzW * fuzzBrdf * ndotl);
        }
    }

    if (sssW > 1e-4 && metal < 0.999) {
        let wrap = 0.55 * sssW;
        let ndotlWrap = clamp((rawNdotL + wrap) / ((1.0 + wrap) * (1.0 + wrap)), 0.0, 1.0);
        let sssTint = mix(baseUnder, pow(max(baseUnder, vec3<f32>(1e-4)), vec3<f32>(0.75)) * vec3<f32>(1.18, 0.86, 0.74), 0.55);
        let back = pow(clamp(dot(v, -l), 0.0, 1.0), 3.0) * 0.25 * sssW;
        let coatAtt = 1.0 - coatW * 0.04;
        let sssContrib = (1.0 - metal) * sssW * coatAtt * sssTint * (ndotlWrap * 0.318309886 + back * 0.318309886);
        slab = slab + sssContrib;
    }

    return slab * radiance;
}

fn evalStudioDome(dir: vec3<f32>) -> vec3<f32> {
    let y = clamp(dir.y * 0.5 + 0.5, 0.0, 1.0);
    let ground = vec3<f32>(0.04, 0.042, 0.048);
    let horizon = vec3<f32>(0.28, 0.29, 0.32);
    let zenith = vec3<f32>(0.56, 0.58, 0.64);
    let sy = smoothstep(0.0, 1.0, y);
    let horizGlow = exp(-dir.y * dir.y * 5.0);
    return mix(ground, zenith, sy) + (horizon - 0.5 * (ground + zenith)) * horizGlow;
}

fn evalStudioIrradiance(n: vec3<f32>) -> vec3<f32> {
    let env = evalStudioDome(n);
    let s1 = max(dot(n, STUDIO_SOFT1_DIR), 0.0);
    let s2 = max(dot(n, STUDIO_SOFT2_DIR), 0.0);
    return env + vec3<f32>(0.95, 0.94, 0.92) * (s1 * 0.062) + vec3<f32>(0.45, 0.49, 0.58) * (s2 * 0.041);
}

fn evalStudioIbl(dir: vec3<f32>, n: vec3<f32>, rough: f32) -> vec3<f32> {
    let env = evalStudioDome(dir);
    let invR = clamp(1.0 - rough, 0.0, 1.0);
    let softFade = invR * invR;
    let lobePow = mix(1.5, 48.0, softFade);
    let soft1 = pow(max(dot(dir, STUDIO_SOFT1_DIR), 0.0), lobePow);
    let soft2 = pow(max(dot(dir, STUDIO_SOFT2_DIR), 0.0), max(1.0, lobePow * 0.5));
    let specEnv = env + vec3<f32>(0.95, 0.94, 0.92) * (soft1 * 1.35 * softFade)
        + vec3<f32>(0.45, 0.49, 0.58) * (soft2 * 0.65 * softFade);
    return mix(evalStudioIrradiance(n), specEnv, invR);
}

fn cameraBasis(camDir: vec3<f32>) -> mat2x3<f32> {
    let worldUp = select(vec3<f32>(0.0, 1.0, 0.0), vec3<f32>(0.0, 0.0, 1.0), abs(camDir.y) > 0.98);
    let camRight = normalize(cross(worldUp, camDir));
    let camUp = cross(camDir, camRight);
    return mat2x3<f32>(camRight, camUp);
}

fn evalViewSpaceMatcap(n: vec3<f32>, viewDir: vec3<f32>, baseLin: vec3<f32>) -> vec3<f32> {
    let basis = cameraBasis(normalize(global.uCameraViewDir));
    let vn = normalize(vec3<f32>(dot(n, basis[0]), dot(n, basis[1]), max(dot(n, viewDir), 0.0)));
    let key = max(dot(vn, normalize(vec3<f32>(-0.35, 0.55, 0.76))), 0.0);
    let fill = max(dot(vn, normalize(vec3<f32>(0.65, -0.25, 0.71))), 0.0);
    let rim = pow(clamp(1.0 - vn.z, 0.0, 1.0), 2.5);
    let spec = pow(max(dot(vn, normalize(vec3<f32>(-0.22, 0.42, 0.88))), 0.0), 28.0);
    let diffuseLight = vec3<f32>(0.24) + vec3<f32>(0.88, 0.87, 0.86) * key + vec3<f32>(0.26, 0.28, 0.32) * fill;
    let hdr = baseLin * diffuseLight + vec3<f32>(0.18) * spec + baseLin * rim * 0.32;
    return linearToSrgb(pbrNeutralToneMap(hdr));
}

fn parallaxOcclusionUv(
    sampleUv: vec2<f32>,
    tileMin: vec2<f32>,
    tileMax: vec2<f32>,
    multiTile: bool,
    gridF: vec2<f32>,
    n: vec3<f32>,
    viewDir: vec3<f32>,
    dp1: vec3<f32>,
    dp2: vec3<f32>,
    gradX: vec2<f32>,
    gradY: vec2<f32>,
    baseH: f32,
    dispScale: f32,
) -> vec2<f32> {
    let ndv = dot(n, viewDir);
    if (ndv <= 0.05) {
        return sampleUv;
    }
    let vTan = viewDir - n * ndv;
    let deltaP = vTan * (2.0 * dispScale / max(ndv, 0.25));
    let area = dot(n, cross(dp1, dp2));
    if (abs(area) <= 1e-18) {
        return sampleUv;
    }
    let dp2perp = cross(dp2, n);
    let dp1perp = cross(n, dp1);
    let a = dot(dp2perp, deltaP) / area;
    let b = dot(dp1perp, deltaP) / area;
    let maxShift = vec2<f32>(0.04) / gridF;
    let uvSpan = clamp(a * gradX + b * gradY, -maxShift, maxShift);
    if (dot(uvSpan, uvSpan) <= 1e-12) {
        return sampleUv;
    }

    var hi = 1.0;
    var hiUv = sampleUv + uvSpan * (hi - baseH);
    hiUv = select(hiUv, clamp(hiUv, tileMin, tileMax), multiTile);
    var hHi = textureSampleLevel(uAormTexImage, texSampler, hiUv, 0.0).a;
    if (hHi >= hi) {
        return hiUv;
    }
    var lo = 0.0;
    var hLo = hHi;
    let stepH = 0.125;
    for (var i = 1; i <= 8; i = i + 1) {
        let cur = max(1.0 - f32(i) * stepH, 0.0);
        var curUv = sampleUv + uvSpan * (cur - baseH);
        curUv = select(curUv, clamp(curUv, tileMin, tileMax), multiTile);
        let hCur = textureSampleLevel(uAormTexImage, texSampler, curUv, 0.0).a;
        if (hCur >= cur) {
            lo = cur;
            hLo = hCur;
            break;
        }
        hi = cur;
        hHi = hCur;
    }
    for (var r = 0; r < 2; r = r + 1) {
        let mid = 0.5 * (lo + hi);
        var midUv = sampleUv + uvSpan * (mid - baseH);
        midUv = select(midUv, clamp(midUv, tileMin, tileMax), multiTile);
        let hMid = textureSampleLevel(uAormTexImage, texSampler, midUv, 0.0).a;
        if (hMid >= mid) {
            lo = mid;
            hLo = hMid;
        } else {
            hi = mid;
            hHi = hMid;
        }
    }
    let dLo = max(hLo - lo, 0.0);
    let dHi = max(hi - hHi, 0.0);
    let t = dLo / max(dLo + dHi, 1e-6);
    let finalH = mix(lo, hi, t);
    let shifted = sampleUv + uvSpan * (finalH - baseH);
    return select(shifted, clamp(shifted, tileMin, tileMax), multiTile);
}

@fragment
fn main(
    @location(0) vWorldPos: vec3<f32>,
    @location(1) vVertNormal: vec3<f32>,
    @location(2) vColor: vec3<f32>,
    @location(3) vUv: vec2<f32>,
    @location(4) vDispHeight: f32,
    @builtin(front_facing) gl_FrontFacing: bool,
) -> FragmentOutput {
    let screenDx = dpdx(vWorldPos);
    let screenDy = -dpdy(vWorldPos);
    let uvFlipped = vec2<f32>(vUv.x, 1.0 - vUv.y);
    let uvDx = dpdx(uvFlipped);
    let uvDy = dpdy(uvFlipped);

    let vertNormLen = length(vVertNormal);
    var n: vec3<f32>;
    if (vertNormLen > 0.2) {
        n = vVertNormal / vertNormLen;
    } else {
        let faceN = cross(screenDx, screenDy);
        let faceLen = length(faceN);
        n = select(vec3<f32>(0.0, 1.0, 0.0), faceN / faceLen, faceLen > 1e-8);
    }

    let viewDir = select(
        normalize(global.uCameraPos - vWorldPos),
        normalize(global.uCameraViewDir),
        global.uCameraOrtho != 0i,
    );
    var rawNdotV = dot(n, viewDir);
    if (!gl_FrontFacing && rawNdotV < -0.25) {
        n = -n;
        rawNdotV = -rawNdotV;
    }
    var ndotv = max(0.0, rawNdotV);

    var base = vColor;
    var ao = 1.0;
    var rough = 0.48;
    var metal = 0.0;
    var heightVal = 0.5;
    var emissive = vec3<f32>(0.0);
    var texAlpha = 1.0;

    let multiTile = global.uUdimGrid.x > 1i || global.uUdimGrid.y > 1i;
    var uv = uvFlipped;
    var gradX = uvDx;
    var gradY = uvDy;
    var gridF = vec2<f32>(1.0, 1.0);
    var tileMin = vec2<f32>(0.0, 0.0);
    var tileMax = vec2<f32>(1.0, 1.0);
    if (multiTile) {
        gridF = vec2<f32>(f32(global.uUdimGrid.x), f32(global.uUdimGrid.y));
        let tile = clamp(floor(vUv), vec2<f32>(0.0), gridF - vec2<f32>(1.0));
        let localUv = clamp(vUv - tile, vec2<f32>(0.0005), vec2<f32>(0.9995));
        uv = vec2<f32>((tile.x + localUv.x) / gridF.x, 1.0 - (tile.y + localUv.y) / gridF.y);
        gradX = uvDx / gridF;
        gradY = uvDy / gridF;
        tileMin = vec2<f32>((tile.x + 0.0005) / gridF.x, 1.0 - (tile.y + 0.9995) / gridF.y);
        tileMax = vec2<f32>((tile.x + 0.9995) / gridF.x, 1.0 - (tile.y + 0.0005) / gridF.y);
    }

    if (global.uDisplacementScale > 0.0 && global.uHasAorm != 0i && global.uChannelSolo == 0i && global.uShadingMode == 0i) {
        uv = parallaxOcclusionUv(
            uv,
            tileMin,
            tileMax,
            multiTile,
            gridF,
            n,
            viewDir,
            screenDx,
            -screenDy,
            gradX,
            gradY,
            vDispHeight,
            global.uDisplacementScale,
        );
    }

    if (global.uHasBaseColor != 0i) {
        let baseSample = textureSampleGrad(uBaseColorTexImage, texSampler, uv, gradX, gradY);
        base = baseSample.rgb;
        texAlpha = baseSample.a;
    }
    if (global.uHasAorm != 0i) {
        let aorm = textureSampleGrad(uAormTexImage, texSampler, uv, gradX, gradY);
        ao = aorm.r;
        rough = aorm.g;
        metal = aorm.b;
        heightVal = aorm.a;
    }
    if (global.uHasEmissive != 0i) {
        emissive = textureSampleGrad(uEmissiveTexImage, texSampler, uv, gradX, gradY).rgb;
    }
    if (global.uHasNormal != 0i) {
        let mapN = textureSampleGrad(uNormalTexImage, texSampler, uv, gradX, gradY).rgb * 2.0 - vec3<f32>(1.0);
        if (dot(mapN.xy, mapN.xy) > 1e-4) {
            n = perturbNormal(n, screenDx, screenDy, uvDx, -uvDy, mapN);
            ndotv = max(0.0, dot(n, viewDir));
        }
    }

    if (global.uChannelSolo == 1i) { return FragmentOutput(vec4<f32>(base, 1.0)); }
    if (global.uChannelSolo == 2i) { return FragmentOutput(vec4<f32>(n * 0.5 + vec3<f32>(0.5), 1.0)); }
    if (global.uChannelSolo == 3i) { return FragmentOutput(vec4<f32>(vec3<f32>(rough), 1.0)); }
    if (global.uChannelSolo == 4i) { return FragmentOutput(vec4<f32>(vec3<f32>(metal), 1.0)); }
    if (global.uChannelSolo == 5i) { return FragmentOutput(vec4<f32>(vec3<f32>(ao), 1.0)); }
    if (global.uChannelSolo == 6i) { return FragmentOutput(vec4<f32>(emissive, 1.0)); }
    if (global.uChannelSolo == 7i) { return FragmentOutput(vec4<f32>(vec3<f32>(heightVal), 1.0)); }
    if (global.uChannelSolo == 8i) { return FragmentOutput(vec4<f32>(vec3<f32>(texAlpha), 1.0)); }

    if (texAlpha < 0.01) {
        discard;
    }

    var coatW = 0.0;
    var coatR = 0.1;
    var fuzzW = 0.0;
    var sssW = 0.0;
    if (global.uHasOpenPbr != 0i) {
        let op = textureSampleGrad(uOpenPbrTexImage, texSampler, uv, gradX, gradY);
        coatW = clamp(op.r, 0.0, 1.0);
        coatR = clamp(op.g, 0.045, 1.0);
        fuzzW = clamp(op.b, 0.0, 1.0);
        sssW = clamp(op.a, 0.0, 1.0);
    }

    let baseLin = srgbToLinear(base);
    if (global.uShadingMode == 1i) {
        let matcapLit = evalViewSpaceMatcap(n, viewDir, baseLin);
        return FragmentOutput(vec4<f32>(clamp(matcapLit, vec3<f32>(0.0), vec3<f32>(1.0)), texAlpha * global.uOpacity));
    }

    let emLin = srgbToLinear(emissive);
    if (global.uShadingMode == 4i) {
        let basis = cameraBasis(normalize(global.uCameraViewDir));
        let vn = normalize(vec3<f32>(dot(n, basis[0]), dot(n, basis[1]), dot(n, viewDir)));
        let key = max(dot(vn, normalize(vec3<f32>(-0.28, 0.62, 0.73))), 0.0);
        let fill = max(dot(vn, normalize(vec3<f32>(0.58, -0.30, 0.76))), 0.0);
        let wrap = clamp(vn.z * 0.5 + 0.5, 0.0, 1.0);
        let spec = pow(max(dot(vn, normalize(vec3<f32>(-0.18, 0.44, 0.88))), 0.0), 14.0);
        let rim = pow(clamp(1.0 - max(vn.z, 0.0), 0.0, 1.0), 3.0);
        let clayLight = vec3<f32>(0.16, 0.165, 0.18) + vec3<f32>(0.76, 0.75, 0.73) * key
            + vec3<f32>(0.22, 0.24, 0.28) * fill + vec3<f32>(0.10) * wrap;
        let hdrClay = baseLin * clayLight * (0.35 + 0.65 * ao) + vec3<f32>(0.075) * spec
            + baseLin * rim * 0.16 + emLin * 2.4;
        let claySrgb = clamp(linearToSrgb(pbrNeutralToneMap(hdrClay)), vec3<f32>(0.0), vec3<f32>(1.0));
        return FragmentOutput(vec4<f32>(claySrgb, texAlpha * global.uOpacity));
    }

    if (global.uShadingMode == 5i) {
        let hemi = clamp(n.y * 0.5 + 0.5, 0.0, 1.0);
        let head = clamp(dot(n, viewDir), 0.0, 1.0);
        let simpleLight = mix(vec3<f32>(0.28, 0.29, 0.32), vec3<f32>(0.54, 0.55, 0.58), hemi) + vec3<f32>(0.44) * head;
        let hdrSimple = baseLin * simpleLight * (0.45 + 0.55 * ao) + emLin * 2.4;
        let simpleSrgb = clamp(linearToSrgb(pbrNeutralToneMap(hdrSimple)), vec3<f32>(0.0), vec3<f32>(1.0));
        return FragmentOutput(vec4<f32>(simpleSrgb, texAlpha * global.uOpacity));
    }

    let direct = evalOpenPbrLight(n, viewDir, KEY_LIGHT_DIR, vec3<f32>(2.45, 2.42, 2.38), baseLin, rough, metal, coatW, coatR, fuzzW, sssW)
        + evalOpenPbrLight(n, viewDir, FILL_LIGHT_DIR, vec3<f32>(0.78, 0.82, 0.90), baseLin, rough, metal, coatW, coatR, fuzzW, sssW)
        + evalOpenPbrLight(n, viewDir, RIM_LIGHT_DIR, vec3<f32>(0.52, 0.55, 0.62), baseLin, rough, metal, coatW, coatR, fuzzW, sssW);

    let rClamped = clamp(rough, 0.045, 1.0);
    let kRIbl = 0.573333;
    let baseDarkIbl = baseLin * (1.0 - kRIbl) / max(vec3<f32>(1.0) - kRIbl * baseLin, vec3<f32>(1e-3));
    let baseIblAlbedo = mix(baseLin, baseDarkIbl, coatW * 0.85);
    let f0 = mix(vec3<f32>(0.04), baseIblAlbedo, metal);
    let envAb = envBRDFApprox(rClamped, ndotv);
    let specBrdf = max(f0 * envAb.x + vec3<f32>(envAb.y), vec3<f32>(0.0));
    let kdIbl = max(vec3<f32>(1.0) - specBrdf, vec3<f32>(0.0)) * (1.0 - metal);
    let irrad = evalStudioIrradiance(n);
    let reflDir = reflect(-viewDir, n);
    let smoothness = clamp(1.0 - rClamped, 0.0, 1.0);
    let specDir = normalize(mix(n, reflDir, smoothness * (sqrt(smoothness) + rClamped)));
    let prefilt = evalStudioIbl(specDir, n, rClamped);
    let specOcc = clamp(pow(ndotv + ao, exp2(-16.0 * rClamped - 1.0)) - 1.0 + ao, 0.0, 1.0);
    var ibl = kdIbl * baseIblAlbedo * irrad * ao + specBrdf * prefilt * specOcc;

    if (coatW > 1e-4) {
        let cr = clamp(coatR, 0.045, 1.0);
        let coatAb = envBRDFApprox(cr, ndotv);
        let coatEnvF = clamp(0.04 * coatAb.x + coatAb.y, 0.0, 1.0);
        let coatSmooth = clamp(1.0 - cr, 0.0, 1.0);
        let coatDir = normalize(mix(n, reflDir, coatSmooth * (sqrt(coatSmooth) + cr)));
        let coatPrefilt = evalStudioIbl(coatDir, n, cr);
        let coatOcc = clamp(pow(ndotv + ao, exp2(-16.0 * cr - 1.0)) - 1.0 + ao, 0.0, 1.0);
        ibl = ibl * (1.0 - coatW * coatEnvF) + vec3<f32>(coatW * coatEnvF) * coatPrefilt * coatOcc;
    }
    if (fuzzW > 1e-4) {
        let fuzzCol = mix(vec3<f32>(1.0), baseLin * 0.65 + vec3<f32>(0.35), 0.35);
        let eFuzz = clamp(0.18 + 0.55 * pow(1.0 - ndotv, 2.2), 0.0, 0.85);
        ibl = ibl * (1.0 - fuzzW * eFuzz) + fuzzCol * (fuzzW * eFuzz) * irrad * ao;
    }

    let hdr = direct * (0.25 + 0.75 * ao) + ibl + emLin * 2.4;
    let lit = linearToSrgb(pbrNeutralToneMap(hdr));
    let xrayFresnel = pow(1.0 - ndotv, 2.2);
    let xrayAlpha = mix(0.28, 0.62, xrayFresnel);
    let alpha = select(texAlpha, xrayAlpha * texAlpha, global.uShadingMode == 3i);
    return FragmentOutput(vec4<f32>(clamp(lit, vec3<f32>(0.0), vec3<f32>(1.0)), alpha * global.uOpacity));
}
