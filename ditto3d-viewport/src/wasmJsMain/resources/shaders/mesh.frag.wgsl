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
    uUdimGrid: vec2<i32>,
}

struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
}

const STUDIO_SOFT1_DIR: vec3<f32> = vec3<f32>(0.5517f, 0.7222f, 0.4213f);
const STUDIO_SOFT2_DIR: vec3<f32> = vec3<f32>(-0.7014f, 0.3808f, -0.6012f);
const KEY_LIGHT_DIR: vec3<f32> = vec3<f32>(0.5767f, 0.6596f, 0.4797f);
const FILL_LIGHT_DIR: vec3<f32> = vec3<f32>(-0.6801f, 0.28f, -0.6781f);
const RIM_LIGHT_DIR: vec3<f32> = vec3<f32>(-0.18f, 0.52f, -0.835f);

@group(0) @binding(6)
var texSampler: sampler;
@group(0) @binding(1)
var<uniform> global: Params;
var<private> vWorldPos_1: vec3<f32>;
var<private> vVertNormal_1: vec3<f32>;
var<private> vColor_1: vec3<f32>;
var<private> vUv_1: vec2<f32>;
@group(0) @binding(2)
var uBaseColorTexImage: texture_2d<f32>;
@group(0) @binding(3)
var uAormTexImage: texture_2d<f32>;
@group(0) @binding(4)
var uEmissiveTexImage: texture_2d<f32>;
@group(0) @binding(5)
var uNormalTexImage: texture_2d<f32>;
var<private> fragColor: vec4<f32>;
var<private> gl_FrontFacing_1: bool;

fn perturbNormal(N: vec3<f32>, dp1_: vec3<f32>, dp2_: vec3<f32>, duv1_: vec2<f32>, duv2_: vec2<f32>, mapN: vec3<f32>) -> vec3<f32> {
    var N_1: vec3<f32>;
    var dp1_1: vec3<f32>;
    var dp2_1: vec3<f32>;
    var duv1_1: vec2<f32>;
    var duv2_1: vec2<f32>;
    var mapN_1: vec3<f32>;
    var dp2perp: vec3<f32>;
    var dp1perp: vec3<f32>;
    var T: vec3<f32>;
    var B: vec3<f32>;
    var invmax: f32;
    var TBN: mat3x3<f32>;

    N_1 = N;
    dp1_1 = dp1_;
    dp2_1 = dp2_;
    duv1_1 = duv1_;
    duv2_1 = duv2_;
    mapN_1 = mapN;
    let _e44 = dp2_1;
    let _e45 = N_1;
    dp2perp = cross(_e44, _e45);
    let _e48 = N_1;
    let _e49 = dp1_1;
    dp1perp = cross(_e48, _e49);
    let _e52 = dp2perp;
    let _e53 = duv1_1;
    let _e56 = dp1perp;
    let _e57 = duv2_1;
    T = ((_e52 * _e53.x) + (_e56 * _e57.x));
    let _e62 = dp2perp;
    let _e63 = duv1_1;
    let _e66 = dp1perp;
    let _e67 = duv2_1;
    B = ((_e62 * _e63.y) + (_e66 * _e67.y));
    let _e72 = T;
    let _e73 = T;
    let _e75 = B;
    let _e76 = B;
    invmax = inverseSqrt((max(dot(_e72, _e73), dot(_e75, _e76)) + 0.00000001f));
    let _e83 = T;
    let _e84 = invmax;
    let _e85 = (_e83 * _e84);
    let _e86 = B;
    let _e87 = invmax;
    let _e88 = (_e86 * _e87);
    let _e89 = N_1;
    TBN = mat3x3<f32>(vec3<f32>(_e85.x, _e85.y, _e85.z), vec3<f32>(_e88.x, _e88.y, _e88.z), vec3<f32>(_e89.x, _e89.y, _e89.z));
    let _e104 = TBN;
    let _e105 = mapN_1;
    return normalize((_e104 * _e105));
}

fn srgbToLinear(c: vec3<f32>) -> vec3<f32> {
    var c_1: vec3<f32>;
    var lo: vec3<f32>;
    var hi: vec3<f32>;

    c_1 = c;
    let _e34 = c_1;
    lo = (_e34 / vec3(12.92f));
    let _e39 = c_1;
    hi = pow(((_e39 + vec3(0.055f)) / vec3(1.055f)), vec3(2.4f));
    let _e50 = lo;
    let _e51 = hi;
    let _e54 = c_1;
    return mix(_e50, _e51, step(vec3(0.04045f), _e54));
}

fn linearToSrgb(c_2: vec3<f32>) -> vec3<f32> {
    var c_3: vec3<f32>;
    var lo_1: vec3<f32>;
    var hi_1: vec3<f32>;

    c_3 = c_2;
    let _e34 = c_3;
    c_3 = max(_e34, vec3(0f));
    let _e38 = c_3;
    lo_1 = (_e38 * 12.92f);
    let _e43 = c_3;
    hi_1 = ((1.055f * pow(_e43, vec3(0.41666666f))) - vec3(0.055f));
    let _e54 = lo_1;
    let _e55 = hi_1;
    let _e58 = c_3;
    return mix(_e54, _e55, step(vec3(0.0031308f), _e58));
}

fn pbrNeutralToneMap(color: vec3<f32>) -> vec3<f32> {
    var color_1: vec3<f32>;
    var startCompression: f32 = 0.76f;
    var desaturation: f32 = 0.15f;
    var x: f32;
    var local: f32;
    var offset: f32;
    var peak: f32;
    var d: f32;
    var newPeak: f32;
    var g: f32;

    color_1 = color;
    let _e40 = color_1;
    let _e42 = color_1;
    let _e44 = color_1;
    x = min(_e40.x, min(_e42.y, _e44.z));
    let _e49 = x;
    if (_e49 < 0.08f) {
        let _e52 = x;
        let _e54 = x;
        let _e56 = x;
        local = (_e52 - ((6.25f * _e54) * _e56));
    } else {
        local = 0.04f;
    }
    let _e61 = local;
    offset = _e61;
    let _e63 = color_1;
    let _e64 = offset;
    color_1 = (_e63 - vec3(_e64));
    let _e67 = color_1;
    let _e69 = color_1;
    let _e71 = color_1;
    peak = max(_e67.x, max(_e69.y, _e71.z));
    let _e76 = peak;
    let _e77 = startCompression;
    if (_e76 < _e77) {
        let _e79 = color_1;
        return _e79;
    }
    let _e81 = startCompression;
    d = (1f - _e81);
    let _e85 = d;
    let _e86 = d;
    let _e88 = peak;
    let _e89 = d;
    let _e91 = startCompression;
    newPeak = (1f - ((_e85 * _e86) / ((_e88 + _e89) - _e91)));
    let _e96 = color_1;
    let _e97 = newPeak;
    let _e98 = peak;
    color_1 = (_e96 * (_e97 / _e98));
    let _e103 = desaturation;
    let _e104 = peak;
    let _e105 = newPeak;
    g = (1f - (1f / ((_e103 * (_e104 - _e105)) + 1f)));
    let _e113 = color_1;
    let _e114 = newPeak;
    let _e116 = g;
    return mix(_e113, vec3(_e114), vec3(_e116));
}

fn D_GGX(ndoth: f32, a2_: f32) -> f32 {
    var ndoth_1: f32;
    var a2_1: f32;
    var d_1: f32;

    ndoth_1 = ndoth;
    a2_1 = a2_;
    let _e36 = ndoth_1;
    let _e37 = a2_1;
    let _e39 = ndoth_1;
    let _e41 = ndoth_1;
    d_1 = ((((_e36 * _e37) - _e39) * _e41) + 1f);
    let _e46 = a2_1;
    let _e48 = d_1;
    let _e50 = d_1;
    return (_e46 / (((3.1415927f * _e48) * _e50) + 0.0000001f));
}

fn V_SmithGGXCorrelated(ndotv: f32, ndotl: f32, a2_2: f32) -> f32 {
    var ndotv_1: f32;
    var ndotl_1: f32;
    var a2_3: f32;
    var gv: f32;
    var gl: f32;

    ndotv_1 = ndotv;
    ndotl_1 = ndotl;
    a2_3 = a2_2;
    let _e38 = ndotl_1;
    let _e39 = ndotv_1;
    let _e40 = ndotv_1;
    let _e43 = a2_3;
    let _e46 = a2_3;
    gv = (_e38 * sqrt((((_e39 * _e40) * (1f - _e43)) + _e46)));
    let _e51 = ndotv_1;
    let _e52 = ndotl_1;
    let _e53 = ndotl_1;
    let _e56 = a2_3;
    let _e59 = a2_3;
    gl = (_e51 * sqrt((((_e52 * _e53) * (1f - _e56)) + _e59)));
    let _e65 = gv;
    let _e66 = gl;
    return (0.5f / max((_e65 + _e66), 0.00001f));
}

fn F_OpenPbr(vdotH: f32, f0_: vec3<f32>, metal: f32) -> vec3<f32> {
    var vdotH_1: f32;
    var f0_1: vec3<f32>;
    var metal_1: f32;
    var mu: f32;
    var u: f32;
    var u2_: f32;
    var u5_: f32;
    var schlick: vec3<f32>;
    var muBar: f32 = 0.14285715f;
    var invDenom: f32;
    var f82Tint: vec3<f32>;
    var fBar: vec3<f32>;
    var b: vec3<f32>;
    var conductor: vec3<f32>;

    vdotH_1 = vdotH;
    f0_1 = f0_;
    metal_1 = metal;
    let _e38 = vdotH_1;
    mu = clamp(_e38, 0f, 1f);
    let _e44 = mu;
    u = (1f - _e44);
    let _e47 = u;
    let _e48 = u;
    u2_ = (_e47 * _e48);
    let _e51 = u2_;
    let _e52 = u2_;
    let _e54 = u;
    u5_ = ((_e51 * _e52) * _e54);
    let _e57 = f0_1;
    let _e60 = f0_1;
    let _e62 = u5_;
    schlick = (_e57 + ((vec3(1f) - _e60) * _e62));
    let _e66 = metal_1;
    if (_e66 <= 0.0001f) {
        let _e69 = schlick;
        return _e69;
    }
    let _e75 = muBar;
    let _e77 = muBar;
    invDenom = (1f / (_e75 * pow((1f - _e77), 6f)));
    let _e86 = f0_1;
    f82Tint = mix(vec3(0.92f), _e86, vec3(0.35f));
    let _e91 = f0_1;
    let _e94 = f0_1;
    let _e97 = muBar;
    fBar = (_e91 + ((vec3(1f) - _e94) * pow((1f - _e97), 5f)));
    let _e104 = fBar;
    let _e107 = f82Tint;
    let _e110 = invDenom;
    b = ((_e104 * (vec3(1f) - _e107)) * _e110);
    let _e113 = schlick;
    let _e114 = b;
    let _e115 = mu;
    let _e117 = u5_;
    let _e118 = u;
    conductor = clamp((_e113 - ((_e114 * _e115) * (_e117 * _e118))), vec3(0f), vec3(1f));
    let _e128 = schlick;
    let _e129 = conductor;
    let _e130 = metal_1;
    return mix(_e128, _e129, vec3(_e130));
}

fn evalEonDiffuse(ndotl_2: f32, ndotv_2: f32, vdotl: f32, rough: f32) -> f32 {
    var ndotl_3: f32;
    var ndotv_3: f32;
    var vdotl_1: f32;
    var rough_1: f32;
    var invPi: f32 = 0.31830987f;
    var c1_: f32 = 0.2877934f;
    var c2_: f32 = 0.07248825f;
    var s: f32;
    var local_1: f32;
    var stinv: f32;
    var af: f32;
    var fSs: f32;
    var gL: f32;
    var gV: f32;
    var eAvg: f32;
    var fMs: f32;

    ndotl_3 = ndotl_2;
    ndotv_3 = ndotv_2;
    vdotl_1 = vdotl;
    rough_1 = rough;
    let _e60 = vdotl_1;
    let _e61 = ndotl_3;
    let _e62 = ndotv_3;
    s = (_e60 - (_e61 * _e62));
    let _e66 = s;
    if (_e66 > 0f) {
        let _e69 = s;
        let _e70 = ndotl_3;
        let _e71 = ndotv_3;
        local_1 = (_e69 / max(max(_e70, _e71), 0.0001f));
    } else {
        let _e76 = s;
        local_1 = _e76;
    }
    let _e78 = local_1;
    stinv = _e78;
    let _e82 = c1_;
    let _e83 = rough_1;
    af = (1f / (1f + (_e82 * _e83)));
    let _e88 = invPi;
    let _e89 = af;
    let _e92 = rough_1;
    let _e93 = stinv;
    fSs = ((_e88 * _e89) * (1f + (_e92 * _e93)));
    let _e98 = c1_;
    let _e99 = ndotl_3;
    let _e100 = ndotl_3;
    let _e101 = ndotl_3;
    let _e105 = c2_;
    let _e106 = rough_1;
    let _e108 = ndotl_3;
    let _e109 = ndotl_3;
    let _e111 = ndotl_3;
    let _e112 = ndotl_3;
    let _e114 = ndotl_3;
    gL = ((_e98 * (_e99 - (_e100 * _e101))) + ((_e105 * _e106) * ((_e108 * _e109) - ((_e111 * _e112) * _e114))));
    let _e120 = c1_;
    let _e121 = ndotv_3;
    let _e122 = ndotv_3;
    let _e123 = ndotv_3;
    let _e127 = c2_;
    let _e128 = rough_1;
    let _e130 = ndotv_3;
    let _e131 = ndotv_3;
    let _e133 = ndotv_3;
    let _e134 = ndotv_3;
    let _e136 = ndotv_3;
    gV = ((_e120 * (_e121 - (_e122 * _e123))) + ((_e127 * _e128) * ((_e130 * _e131) - ((_e133 * _e134) * _e136))));
    let _e142 = af;
    let _e144 = c2_;
    let _e147 = rough_1;
    eAvg = (_e142 * (1f + ((_e144 / 3f) * _e147)));
    let _e152 = invPi;
    let _e155 = af;
    let _e157 = rough_1;
    let _e158 = gL;
    let _e167 = af;
    let _e169 = rough_1;
    let _e170 = gV;
    let _e178 = eAvg;
    fMs = (((_e152 * max(0f, (1f - (_e155 * (1f + (_e157 * _e158)))))) * max(0f, (1f - (_e167 * (1f + (_e169 * _e170)))))) / max((1f - _e178), 0.0001f));
    let _e184 = fSs;
    let _e185 = fMs;
    return max((_e184 + (_e185 * 0.25f)), 0f);
}

fn envBRDFApprox(rough_2: f32, ndotv_4: f32) -> vec2<f32> {
    var rough_3: f32;
    var ndotv_5: f32;
    var c0_: vec4<f32> = vec4<f32>(-1f, -0.0275f, -0.572f, 0.022f);
    var c1_1: vec4<f32> = vec4<f32>(1f, 0.0425f, 1.04f, -0.04f);
    var r: vec4<f32>;
    var a004_: f32;

    rough_3 = rough_2;
    ndotv_5 = ndotv_4;
    let _e52 = rough_3;
    let _e53 = c0_;
    let _e55 = c1_1;
    r = ((_e52 * _e53) + _e55);
    let _e58 = r;
    let _e60 = r;
    let _e65 = ndotv_5;
    let _e69 = r;
    let _e72 = r;
    a004_ = ((min((_e58.x * _e60.x), exp2((-9.28f * _e65))) * _e69.x) + _e72.y);
    let _e80 = a004_;
    let _e82 = r;
    return ((vec2<f32>(-1.04f, 1.04f) * _e80) + _e82.zw);
}

fn evalOpenPbrLight(N_2: vec3<f32>, V: vec3<f32>, L: vec3<f32>, radiance: vec3<f32>, baseLin: vec3<f32>, rough_4: f32, metal_2: f32) -> vec3<f32> {
    var N_3: vec3<f32>;
    var V_1: vec3<f32>;
    var L_1: vec3<f32>;
    var radiance_1: vec3<f32>;
    var baseLin_1: vec3<f32>;
    var rough_5: f32;
    var metal_3: f32;
    var ndotl_4: f32;
    var ndotv_6: f32;
    var H: vec3<f32>;
    var ndoth_2: f32;
    var vdoth: f32;
    var r_1: f32;
    var a: f32;
    var a2_4: f32;
    var f0_2: vec3<f32>;
    var F: vec3<f32>;
    var D: f32;
    var Vis: f32;
    var abV: vec2<f32>;
    var abL: vec2<f32>;
    var eSs: f32;
    var multiScatter: vec3<f32>;
    var spec: vec3<f32>;
    var eSpecV: vec3<f32>;
    var eSpecL: vec3<f32>;
    var kd: vec3<f32>;
    var diff: vec3<f32>;

    N_3 = N_2;
    V_1 = V;
    L_1 = L;
    radiance_1 = radiance;
    baseLin_1 = baseLin;
    rough_5 = rough_4;
    metal_3 = metal_2;
    let _e46 = N_3;
    let _e47 = L_1;
    ndotl_4 = max(dot(_e46, _e47), 0f);
    let _e52 = ndotl_4;
    if (_e52 <= 0.00001f) {
        return vec3(0f);
    }
    let _e57 = N_3;
    let _e58 = V_1;
    ndotv_6 = max(dot(_e57, _e58), 0.0001f);
    let _e63 = V_1;
    let _e64 = L_1;
    H = normalize((_e63 + _e64));
    let _e68 = N_3;
    let _e69 = H;
    ndoth_2 = max(dot(_e68, _e69), 0f);
    let _e74 = V_1;
    let _e75 = H;
    vdoth = max(dot(_e74, _e75), 0f);
    let _e80 = rough_5;
    r_1 = clamp(_e80, 0.045f, 1f);
    let _e85 = r_1;
    let _e86 = r_1;
    a = (_e85 * _e86);
    let _e89 = a;
    let _e90 = a;
    a2_4 = (_e89 * _e90);
    let _e95 = baseLin_1;
    let _e96 = metal_3;
    f0_2 = mix(vec3(0.04f), _e95, vec3(_e96));
    let _e100 = vdoth;
    let _e101 = f0_2;
    let _e102 = metal_3;
    let _e103 = F_OpenPbr(_e100, _e101, _e102);
    F = _e103;
    let _e105 = ndoth_2;
    let _e106 = a2_4;
    let _e107 = D_GGX(_e105, _e106);
    D = _e107;
    let _e109 = ndotv_6;
    let _e110 = ndotl_4;
    let _e111 = a2_4;
    let _e112 = V_SmithGGXCorrelated(_e109, _e110, _e111);
    Vis = _e112;
    let _e114 = r_1;
    let _e115 = ndotv_6;
    let _e116 = envBRDFApprox(_e114, _e115);
    abV = _e116;
    let _e118 = r_1;
    let _e119 = ndotl_4;
    let _e120 = envBRDFApprox(_e118, _e119);
    abL = _e120;
    let _e122 = abV;
    let _e124 = abV;
    eSs = clamp((_e122.x + _e124.y), 0.08f, 1f);
    let _e132 = f0_2;
    let _e134 = eSs;
    multiScatter = (vec3(1f) + (_e132 * ((1f / _e134) - 1f)));
    let _e142 = D;
    let _e143 = Vis;
    let _e145 = F;
    let _e147 = multiScatter;
    spec = (((_e142 * _e143) * _e145) * _e147);
    let _e150 = f0_2;
    let _e151 = abV;
    let _e154 = abV;
    eSpecV = clamp(((_e150 * _e151.x) + vec3(_e154.y)), vec3(0f), vec3(1f));
    let _e164 = f0_2;
    let _e165 = abL;
    let _e168 = abL;
    eSpecL = clamp(((_e164 * _e165.x) + vec3(_e168.y)), vec3(0f), vec3(1f));
    let _e180 = eSpecV;
    let _e181 = eSpecL;
    let _e185 = metal_3;
    kd = ((vec3(1f) - max(_e180, _e181)) * (1f - _e185));
    let _e189 = kd;
    let _e190 = baseLin_1;
    let _e192 = ndotl_4;
    let _e193 = ndotv_6;
    let _e194 = V_1;
    let _e195 = L_1;
    let _e197 = r_1;
    let _e198 = evalEonDiffuse(_e192, _e193, dot(_e194, _e195), _e197);
    diff = ((_e189 * _e190) * _e198);
    let _e201 = diff;
    let _e202 = spec;
    let _e204 = radiance_1;
    let _e206 = ndotl_4;
    return (((_e201 + _e202) * _e204) * _e206);
}

fn evalStudioDome(dir: vec3<f32>) -> vec3<f32> {
    var dir_1: vec3<f32>;
    var y: f32;
    var ground: vec3<f32> = vec3<f32>(0.04f, 0.042f, 0.048f);
    var horizon: vec3<f32> = vec3<f32>(0.28f, 0.29f, 0.32f);
    var zenith: vec3<f32> = vec3<f32>(0.56f, 0.58f, 0.64f);
    var sy: f32;
    var horizGlow: f32;

    dir_1 = dir;
    let _e39 = dir_1;
    y = clamp(((_e39.y * 0.5f) + 0.5f), 0f, 1f);
    let _e66 = y;
    sy = smoothstep(0f, 1f, _e66);
    let _e69 = dir_1;
    let _e72 = dir_1;
    horizGlow = exp(((-(_e69.y) * _e72.y) * 5f));
    let _e79 = ground;
    let _e80 = zenith;
    let _e81 = sy;
    let _e84 = horizon;
    let _e86 = ground;
    let _e87 = zenith;
    let _e91 = horizGlow;
    return (mix(_e79, _e80, vec3(_e81)) + ((_e84 - (0.5f * (_e86 + _e87))) * _e91));
}

fn evalStudioIrradiance(n: vec3<f32>) -> vec3<f32> {
    var n_1: vec3<f32>;
    var env: vec3<f32>;
    var s1_: f32;
    var s2_: f32;

    n_1 = n;
    let _e39 = n_1;
    let _e40 = evalStudioDome(_e39);
    env = _e40;
    let _e42 = n_1;
    s1_ = max(dot(_e42, STUDIO_SOFT1_DIR), 0f);
    let _e47 = n_1;
    s2_ = max(dot(_e47, STUDIO_SOFT2_DIR), 0f);
    let _e52 = env;
    let _e57 = s1_;
    let _e66 = s2_;
    return ((_e52 + (vec3<f32>(0.95f, 0.94f, 0.92f) * (_e57 * 0.062f))) + (vec3<f32>(0.45f, 0.49f, 0.58f) * (_e66 * 0.041f)));
}

fn evalStudioIbl(dir_2: vec3<f32>, n_2: vec3<f32>, rough_6: f32) -> vec3<f32> {
    var dir_3: vec3<f32>;
    var n_3: vec3<f32>;
    var rough_7: f32;
    var env_1: vec3<f32>;
    var invR: f32;
    var softFade: f32;
    var lobePow: f32;
    var soft1_: f32;
    var soft2_: f32;
    var specEnv: vec3<f32>;

    dir_3 = dir_2;
    n_3 = n_2;
    rough_7 = rough_6;
    let _e43 = dir_3;
    let _e44 = evalStudioDome(_e43);
    env_1 = _e44;
    let _e47 = rough_7;
    invR = clamp((1f - _e47), 0f, 1f);
    let _e53 = invR;
    let _e54 = invR;
    softFade = (_e53 * _e54);
    let _e59 = softFade;
    lobePow = mix(1.5f, 48f, _e59);
    let _e62 = dir_3;
    let _e66 = lobePow;
    soft1_ = pow(max(dot(_e62, STUDIO_SOFT1_DIR), 0f), _e66);
    let _e69 = dir_3;
    let _e74 = lobePow;
    soft2_ = pow(max(dot(_e69, STUDIO_SOFT2_DIR), 0f), max(1f, (_e74 * 0.5f)));
    let _e80 = env_1;
    let _e85 = soft1_;
    let _e88 = softFade;
    let _e96 = soft2_;
    let _e99 = softFade;
    specEnv = ((_e80 + (vec3<f32>(0.95f, 0.94f, 0.92f) * ((_e85 * 1.35f) * _e88))) + (vec3<f32>(0.45f, 0.49f, 0.58f) * ((_e96 * 0.65f) * _e99)));
    let _e104 = n_3;
    let _e105 = evalStudioIrradiance(_e104);
    let _e106 = specEnv;
    let _e107 = invR;
    return mix(_e105, _e106, vec3(_e107));
}

fn evalViewSpaceMatcap(n_4: vec3<f32>, viewDir: vec3<f32>, baseLin_2: vec3<f32>) -> vec3<f32> {
    var n_5: vec3<f32>;
    var viewDir_1: vec3<f32>;
    var baseLin_3: vec3<f32>;
    var local_2: vec3<f32>;
    var worldUp: vec3<f32>;
    var camRight: vec3<f32>;
    var camUp: vec3<f32>;
    var vn: vec3<f32>;
    var key: f32;
    var fill: f32;
    var rim: f32;
    var spec_1: f32;
    var diffuseLight: vec3<f32>;
    var hdr: vec3<f32>;

    n_5 = n_4;
    viewDir_1 = viewDir;
    baseLin_3 = baseLin_2;
    let _e43 = viewDir_1;
    if (abs(_e43.y) > 0.98f) {
        local_2 = vec3<f32>(0f, 0f, 1f);
    } else {
        local_2 = vec3<f32>(0f, 1f, 0f);
    }
    let _e57 = local_2;
    worldUp = _e57;
    let _e59 = worldUp;
    let _e60 = viewDir_1;
    camRight = normalize(cross(_e59, _e60));
    let _e64 = viewDir_1;
    let _e65 = camRight;
    camUp = cross(_e64, _e65);
    let _e68 = n_5;
    let _e69 = camRight;
    let _e71 = n_5;
    let _e72 = camUp;
    let _e74 = n_5;
    let _e75 = viewDir_1;
    vn = normalize(vec3<f32>(dot(_e68, _e69), dot(_e71, _e72), max(dot(_e74, _e75), 0f)));
    let _e82 = vn;
    key = max(dot(_e82, vec3<f32>(-0.3495459f, 0.5492864f, 0.75901395f)), 0f);
    let _e97 = vn;
    fill = max(dot(_e97, vec3<f32>(0.6535717f, -0.25137374f, 0.7139014f)), 0f);
    let _e113 = vn;
    rim = pow(clamp((1f - _e113.z), 0f, 1f), 2.5f);
    let _e122 = vn;
    spec_1 = pow(max(dot(_e122, vec3<f32>(-0.22008805f, 0.42016807f, 0.8803522f)), 0f), 28f);
    let _e145 = key;
    let _e152 = fill;
    diffuseLight = ((vec3(0.24f) + (vec3<f32>(0.88f, 0.87f, 0.86f) * _e145)) + (vec3<f32>(0.26f, 0.28f, 0.32f) * _e152));
    let _e156 = baseLin_3;
    let _e157 = diffuseLight;
    let _e161 = spec_1;
    let _e164 = baseLin_3;
    let _e165 = rim;
    hdr = (((_e156 * _e157) + (vec3(0.18f) * _e161)) + ((_e164 * _e165) * 0.32f));
    let _e171 = hdr;
    let _e172 = pbrNeutralToneMap(_e171);
    let _e173 = linearToSrgb(_e172);
    return _e173;
}

fn main_1() {
    var screenDx: vec3<f32>;
    var screenDy: vec3<f32>;
    var uvDx: vec2<f32>;
    var uvDy: vec2<f32>;
    var vertNormLen: f32;
    var n_6: vec3<f32>;
    var faceN: vec3<f32>;
    var faceLen: f32;
    var local_3: vec3<f32>;
    var local_4: vec3<f32>;
    var viewDir_2: vec3<f32>;
    var rawNdotV: f32;
    var ndotv_7: f32;
    var base: vec3<f32>;
    var ao: f32 = 1f;
    var rough_8: f32 = 0.48f;
    var metal_4: f32 = 0f;
    var emissive: vec3<f32> = vec3(0f);
    var uvFlipped: vec2<f32>;
    var multiTile: bool;
    var uv: vec2<f32>;
    var duv1_2: vec2<f32> = vec2(0f);
    var duv2_2: vec2<f32> = vec2(0f);
    var gradX: vec2<f32> = vec2(0f);
    var gradY: vec2<f32> = vec2(0f);
    var gridF: vec2<f32>;
    var tile: vec2<f32>;
    var localUv: vec2<f32>;
    var local_5: vec3<f32>;
    var local_6: vec3<f32>;
    var aorm: vec3<f32>;
    var local_7: vec3<f32>;
    var local_8: vec3<f32>;
    var mapN_2: vec3<f32>;
    var baseLin_4: vec3<f32>;
    var local_9: f32;
    var local_10: f32;
    var texAlpha: f32;
    var matcapLit: vec3<f32>;
    var emLin: vec3<f32>;
    var local_11: vec3<f32>;
    var worldUp_1: vec3<f32>;
    var camRight_1: vec3<f32>;
    var camUp_1: vec3<f32>;
    var vn_1: vec3<f32>;
    var key_1: f32;
    var fill_1: f32;
    var wrap: f32;
    var spec_2: f32;
    var rim_1: f32;
    var clayLight: vec3<f32>;
    var hdrClay: vec3<f32>;
    var hemi: f32;
    var head: f32;
    var simpleLight: vec3<f32>;
    var hdrSimple: vec3<f32>;
    var direct: vec3<f32>;
    var rClamped: f32;
    var f0_3: vec3<f32>;
    var envAb: vec2<f32>;
    var specBrdf: vec3<f32>;
    var kd_ibl: vec3<f32>;
    var irrad: vec3<f32>;
    var reflDir: vec3<f32>;
    var smoothness: f32;
    var specDir: vec3<f32>;
    var prefilt: vec3<f32>;
    var specOcc: f32;
    var ibl: vec3<f32>;
    var hdr_1: vec3<f32>;
    var lit: vec3<f32>;
    var xrayFresnel: f32;
    var xrayAlpha: f32;
    var local_12: f32;
    var alpha: f32;

    let _e37 = vWorldPos_1;
    let _e38 = dpdx(_e37);
    screenDx = _e38;
    let _e40 = vWorldPos_1;
    let _e41 = dpdy(_e40);
    screenDy = -(_e41);
    let _e44 = vUv_1;
    let _e47 = vUv_1;
    let _e51 = dpdx(vec2<f32>(_e44.x, (1f - _e47.y)));
    uvDx = _e51;
    let _e53 = vUv_1;
    let _e56 = vUv_1;
    let _e60 = dpdy(vec2<f32>(_e53.x, (1f - _e56.y)));
    uvDy = _e60;
    let _e62 = vVertNormal_1;
    vertNormLen = length(_e62);
    let _e66 = vertNormLen;
    if (_e66 > 0.2f) {
        {
            let _e69 = vVertNormal_1;
            let _e70 = vertNormLen;
            n_6 = (_e69 / vec3(_e70));
        }
    } else {
        {
            let _e73 = screenDx;
            let _e74 = screenDy;
            faceN = cross(_e73, _e74);
            let _e77 = faceN;
            faceLen = length(_e77);
            let _e80 = faceLen;
            if (_e80 > 0.00000001f) {
                let _e83 = faceN;
                let _e84 = faceLen;
                local_3 = (_e83 / vec3(_e84));
            } else {
                local_3 = vec3<f32>(0f, 1f, 0f);
            }
            let _e92 = local_3;
            n_6 = _e92;
        }
    }
    let _e93 = global.uCameraOrtho;
    if (_e93 != 0i) {
        let _e96 = global.uCameraViewDir;
        local_4 = normalize(_e96);
    } else {
        let _e98 = global.uCameraPos;
        let _e99 = vWorldPos_1;
        local_4 = normalize((_e98 - _e99));
    }
    let _e103 = local_4;
    viewDir_2 = _e103;
    let _e105 = n_6;
    let _e106 = viewDir_2;
    rawNdotV = dot(_e105, _e106);
    let _e110 = gl_FrontFacing_1;
    let _e112 = rawNdotV;
    if (!(_e110) && (_e112 < -0.25f)) {
        {
            let _e117 = n_6;
            n_6 = -(_e117);
            let _e119 = rawNdotV;
            rawNdotV = -(_e119);
        }
    }
    let _e122 = rawNdotV;
    ndotv_7 = max(0f, _e122);
    let _e125 = vColor_1;
    base = _e125;
    let _e127 = base;
    let _e131 = base;
    let _e136 = base;
    if (((_e127.x > 0.98f) && (_e131.y > 0.98f)) && (_e136.z > 0.98f)) {
        {
            base = vec3<f32>(0.71f, 0.72f, 0.74f);
        }
    }
    let _e154 = vUv_1;
    let _e157 = vUv_1;
    uvFlipped = vec2<f32>(_e154.x, (1f - _e157.y));
    let _e162 = global.uUdimGrid;
    let _e166 = global.uUdimGrid;
    multiTile = ((_e162.x > 1i) || (_e166.y > 1i));
    let _e172 = uvFlipped;
    uv = _e172;
    let _e186 = multiTile;
    let _e187 = global.uHasNormal;
    if (_e186 || (_e187 != 0i)) {
        {
            let _e191 = uvDx;
            duv1_2 = _e191;
            let _e192 = uvDy;
            duv2_2 = _e192;
        }
    }
    let _e193 = multiTile;
    if _e193 {
        {
            let _e194 = global.uUdimGrid;
            let _e197 = global.uUdimGrid;
            gridF = vec2<f32>(f32(_e194.x), f32(_e197.y));
            let _e202 = vUv_1;
            let _e206 = gridF;
            tile = clamp(floor(_e202), vec2(0f), (_e206 - vec2(1f)));
            let _e212 = vUv_1;
            let _e213 = tile;
            localUv = clamp((_e212 - _e213), vec2(0.0005f), vec2(0.9995f));
            let _e221 = tile;
            let _e223 = localUv;
            let _e226 = gridF;
            let _e230 = tile;
            let _e232 = localUv;
            let _e235 = gridF;
            uv = vec2<f32>(((_e221.x + _e223.x) / _e226.x), (1f - ((_e230.y + _e232.y) / _e235.y)));
            let _e240 = duv1_2;
            let _e241 = gridF;
            gradX = (_e240 / _e241);
            let _e243 = duv2_2;
            let _e244 = gridF;
            gradY = (_e243 / _e244);
        }
    }
    let _e246 = global.uHasBaseColor;
    if (_e246 != 0i) {
        {
            let _e249 = multiTile;
            if _e249 {
                let _e250 = uv;
                let _e251 = gradX;
                let _e252 = gradY;
                let _e253 = textureSampleGrad(uBaseColorTexImage, texSampler, _e250, _e251, _e252);
                local_5 = _e253.xyz;
            } else {
                let _e255 = uv;
                let _e256 = uvDx;
                let _e257 = uvDy;
                let _e258 = textureSampleGrad(uBaseColorTexImage, texSampler, _e255, _e256, _e257);
                local_5 = _e258.xyz;
            }
            let _e261 = local_5;
            base = _e261;
        }
    }
    let _e262 = global.uHasAorm;
    if (_e262 != 0i) {
        {
            let _e265 = multiTile;
            if _e265 {
                let _e266 = uv;
                let _e267 = gradX;
                let _e268 = gradY;
                let _e269 = textureSampleGrad(uAormTexImage, texSampler, _e266, _e267, _e268);
                local_6 = _e269.xyz;
            } else {
                let _e271 = uv;
                let _e272 = uvDx;
                let _e273 = uvDy;
                let _e274 = textureSampleGrad(uAormTexImage, texSampler, _e271, _e272, _e273);
                local_6 = _e274.xyz;
            }
            let _e277 = local_6;
            aorm = _e277;
            let _e279 = aorm;
            ao = _e279.x;
            let _e281 = aorm;
            rough_8 = _e281.y;
            let _e283 = aorm;
            metal_4 = _e283.z;
        }
    }
    let _e285 = global.uHasEmissive;
    if (_e285 != 0i) {
        {
            let _e288 = multiTile;
            if _e288 {
                let _e289 = uv;
                let _e290 = gradX;
                let _e291 = gradY;
                let _e292 = textureSampleGrad(uEmissiveTexImage, texSampler, _e289, _e290, _e291);
                local_7 = _e292.xyz;
            } else {
                let _e294 = uv;
                let _e295 = uvDx;
                let _e296 = uvDy;
                let _e297 = textureSampleGrad(uEmissiveTexImage, texSampler, _e294, _e295, _e296);
                local_7 = _e297.xyz;
            }
            let _e300 = local_7;
            emissive = _e300;
        }
    }
    let _e301 = global.uHasNormal;
    if (_e301 != 0i) {
        {
            let _e304 = multiTile;
            if _e304 {
                let _e305 = uv;
                let _e306 = gradX;
                let _e307 = gradY;
                let _e308 = textureSampleGrad(uNormalTexImage, texSampler, _e305, _e306, _e307);
                local_8 = _e308.xyz;
            } else {
                let _e310 = uv;
                let _e311 = uvDx;
                let _e312 = uvDy;
                let _e313 = textureSampleGrad(uNormalTexImage, texSampler, _e310, _e311, _e312);
                local_8 = _e313.xyz;
            }
            let _e316 = local_8;
            mapN_2 = ((_e316 * 2f) - vec3(1f));
            let _e323 = mapN_2;
            let _e325 = mapN_2;
            if (dot(_e323.xy, _e325.xy) > 0.0001f) {
                {
                    let _e330 = n_6;
                    let _e331 = screenDx;
                    let _e332 = screenDy;
                    let _e333 = duv1_2;
                    let _e334 = duv2_2;
                    let _e336 = mapN_2;
                    let _e337 = perturbNormal(_e330, _e331, _e332, _e333, -(_e334), _e336);
                    n_6 = _e337;
                    let _e339 = n_6;
                    let _e340 = viewDir_2;
                    ndotv_7 = max(0f, dot(_e339, _e340));
                }
            }
        }
    }
    let _e343 = global.uChannelSolo;
    if (_e343 == 1i) {
        {
            let _e346 = base;
            fragColor = vec4<f32>(_e346.x, _e346.y, _e346.z, 1f);
            return;
        }
    }
    let _e352 = global.uChannelSolo;
    if (_e352 == 2i) {
        {
            let _e355 = n_6;
            let _e360 = ((_e355 * 0.5f) + vec3(0.5f));
            fragColor = vec4<f32>(_e360.x, _e360.y, _e360.z, 1f);
            return;
        }
    }
    let _e366 = global.uChannelSolo;
    if (_e366 == 3i) {
        {
            let _e369 = rough_8;
            let _e370 = vec3(_e369);
            fragColor = vec4<f32>(_e370.x, _e370.y, _e370.z, 1f);
            return;
        }
    }
    let _e376 = global.uChannelSolo;
    if (_e376 == 4i) {
        {
            let _e379 = metal_4;
            let _e380 = vec3(_e379);
            fragColor = vec4<f32>(_e380.x, _e380.y, _e380.z, 1f);
            return;
        }
    }
    let _e386 = global.uChannelSolo;
    if (_e386 == 5i) {
        {
            let _e389 = ao;
            let _e390 = vec3(_e389);
            fragColor = vec4<f32>(_e390.x, _e390.y, _e390.z, 1f);
            return;
        }
    }
    let _e396 = global.uChannelSolo;
    if (_e396 == 6i) {
        {
            let _e399 = emissive;
            fragColor = vec4<f32>(_e399.x, _e399.y, _e399.z, 1f);
            return;
        }
    }
    let _e405 = base;
    let _e406 = srgbToLinear(_e405);
    baseLin_4 = _e406;
    let _e408 = global.uHasBaseColor;
    if (_e408 != 0i) {
        let _e411 = multiTile;
        if _e411 {
            let _e412 = uv;
            let _e413 = gradX;
            let _e414 = gradY;
            let _e415 = textureSampleGrad(uBaseColorTexImage, texSampler, _e412, _e413, _e414);
            local_9 = _e415.w;
        } else {
            let _e417 = uv;
            let _e418 = uvDx;
            let _e419 = uvDy;
            let _e420 = textureSampleGrad(uBaseColorTexImage, texSampler, _e417, _e418, _e419);
            local_9 = _e420.w;
        }
        let _e423 = local_9;
        local_10 = _e423;
    } else {
        local_10 = 1f;
    }
    let _e426 = local_10;
    texAlpha = _e426;
    let _e428 = global.uShadingMode;
    if (_e428 == 1i) {
        {
            let _e431 = n_6;
            let _e432 = viewDir_2;
            let _e433 = baseLin_4;
            let _e434 = evalViewSpaceMatcap(_e431, _e432, _e433);
            matcapLit = _e434;
            let _e436 = matcapLit;
            let _e441 = clamp(_e436, vec3(0f), vec3(1f));
            let _e442 = texAlpha;
            let _e443 = global.uOpacity;
            fragColor = vec4<f32>(_e441.x, _e441.y, _e441.z, (_e442 * _e443));
            return;
        }
    }
    let _e449 = emissive;
    let _e450 = srgbToLinear(_e449);
    emLin = _e450;
    let _e452 = global.uShadingMode;
    if (_e452 == 4i) {
        {
            let _e455 = viewDir_2;
            if (abs(_e455.y) > 0.98f) {
                local_11 = vec3<f32>(0f, 0f, 1f);
            } else {
                local_11 = vec3<f32>(0f, 1f, 0f);
            }
            let _e469 = local_11;
            worldUp_1 = _e469;
            let _e471 = worldUp_1;
            let _e472 = viewDir_2;
            camRight_1 = normalize(cross(_e471, _e472));
            let _e476 = viewDir_2;
            let _e477 = camRight_1;
            camUp_1 = cross(_e476, _e477);
            let _e480 = n_6;
            let _e481 = camRight_1;
            let _e483 = n_6;
            let _e484 = camUp_1;
            let _e486 = n_6;
            let _e487 = viewDir_2;
            vn_1 = normalize(vec3<f32>(dot(_e480, _e481), dot(_e483, _e484), dot(_e486, _e487)));
            let _e492 = vn_1;
            key_1 = max(dot(_e492, vec3<f32>(-0.28060395f, 0.6213373f, 0.73157454f)), 0f);
            let _e507 = vn_1;
            fill_1 = max(dot(_e507, vec3<f32>(0.5788435f, -0.29940182f, 0.7584846f)), 0f);
            let _e522 = vn_1;
            wrap = clamp(((_e522.z * 0.5f) + 0.5f), 0f, 1f);
            let _e532 = vn_1;
            spec_2 = pow(max(dot(_e532, vec3<f32>(-0.17996404f, 0.43991205f, 0.8798241f)), 0f), 14f);
            let _e550 = vn_1;
            rim_1 = pow(clamp((1f - max(_e550.z, 0f)), 0f, 1f), 3f);
            let _e569 = key_1;
            let _e576 = fill_1;
            let _e581 = wrap;
            clayLight = (((vec3<f32>(0.16f, 0.165f, 0.18f) + (vec3<f32>(0.76f, 0.75f, 0.73f) * _e569)) + (vec3<f32>(0.22f, 0.24f, 0.28f) * _e576)) + (vec3(0.1f) * _e581));
            let _e585 = baseLin_4;
            let _e586 = clayLight;
            let _e590 = ao;
            let _e596 = spec_2;
            let _e599 = baseLin_4;
            let _e600 = rim_1;
            let _e605 = emLin;
            hdrClay = (((((_e585 * _e586) * (0.35f + (0.65f * _e590))) + (vec3(0.075f) * _e596)) + ((_e599 * _e600) * 0.16f)) + (_e605 * 2.4f));
            let _e610 = hdrClay;
            let _e611 = pbrNeutralToneMap(_e610);
            let _e612 = linearToSrgb(_e611);
            let _e617 = clamp(_e612, vec3(0f), vec3(1f));
            let _e618 = texAlpha;
            let _e619 = global.uOpacity;
            fragColor = vec4<f32>(_e617.x, _e617.y, _e617.z, (_e618 * _e619));
            return;
        }
    }
    let _e625 = global.uShadingMode;
    if (_e625 == 5i) {
        {
            let _e628 = n_6;
            hemi = clamp(((_e628.y * 0.5f) + 0.5f), 0f, 1f);
            let _e638 = n_6;
            let _e639 = viewDir_2;
            head = clamp(dot(_e638, _e639), 0f, 1f);
            let _e653 = hemi;
            let _e658 = head;
            simpleLight = (mix(vec3<f32>(0.28f, 0.29f, 0.32f), vec3<f32>(0.54f, 0.55f, 0.58f), vec3(_e653)) + (vec3(0.44f) * _e658));
            let _e662 = baseLin_4;
            let _e663 = simpleLight;
            let _e667 = ao;
            let _e671 = emLin;
            hdrSimple = (((_e662 * _e663) * (0.45f + (0.55f * _e667))) + (_e671 * 2.4f));
            let _e676 = hdrSimple;
            let _e677 = pbrNeutralToneMap(_e676);
            let _e678 = linearToSrgb(_e677);
            let _e683 = clamp(_e678, vec3(0f), vec3(1f));
            let _e684 = texAlpha;
            let _e685 = global.uOpacity;
            fragColor = vec4<f32>(_e683.x, _e683.y, _e683.z, (_e684 * _e685));
            return;
        }
    }
    let _e691 = n_6;
    let _e692 = viewDir_2;
    let _e697 = baseLin_4;
    let _e698 = rough_8;
    let _e699 = metal_4;
    let _e700 = evalOpenPbrLight(_e691, _e692, KEY_LIGHT_DIR, vec3<f32>(2.45f, 2.42f, 2.38f), _e697, _e698, _e699);
    let _e701 = n_6;
    let _e702 = viewDir_2;
    let _e707 = baseLin_4;
    let _e708 = rough_8;
    let _e709 = metal_4;
    let _e710 = evalOpenPbrLight(_e701, _e702, FILL_LIGHT_DIR, vec3<f32>(0.78f, 0.82f, 0.9f), _e707, _e708, _e709);
    let _e712 = n_6;
    let _e713 = viewDir_2;
    let _e718 = baseLin_4;
    let _e719 = rough_8;
    let _e720 = metal_4;
    let _e721 = evalOpenPbrLight(_e712, _e713, RIM_LIGHT_DIR, vec3<f32>(0.52f, 0.55f, 0.62f), _e718, _e719, _e720);
    direct = ((_e700 + _e710) + _e721);
    let _e724 = rough_8;
    rClamped = clamp(_e724, 0.045f, 1f);
    let _e731 = baseLin_4;
    let _e732 = metal_4;
    f0_3 = mix(vec3(0.04f), _e731, vec3(_e732));
    let _e736 = rClamped;
    let _e737 = ndotv_7;
    let _e738 = envBRDFApprox(_e736, _e737);
    envAb = _e738;
    let _e740 = f0_3;
    let _e741 = envAb;
    let _e744 = envAb;
    specBrdf = max(((_e740 * _e741.x) + vec3(_e744.y)), vec3(0f));
    let _e754 = specBrdf;
    let _e760 = metal_4;
    kd_ibl = (max((vec3(1f) - _e754), vec3(0f)) * (1f - _e760));
    let _e764 = n_6;
    let _e765 = evalStudioIrradiance(_e764);
    irrad = _e765;
    let _e767 = viewDir_2;
    let _e769 = n_6;
    reflDir = reflect(-(_e767), _e769);
    let _e773 = rClamped;
    smoothness = clamp((1f - _e773), 0f, 1f);
    let _e779 = n_6;
    let _e780 = reflDir;
    let _e781 = smoothness;
    let _e782 = smoothness;
    let _e784 = rClamped;
    specDir = normalize(mix(_e779, _e780, vec3((_e781 * (sqrt(_e782) + _e784)))));
    let _e791 = specDir;
    let _e792 = n_6;
    let _e793 = rClamped;
    let _e794 = evalStudioIbl(_e791, _e792, _e793);
    prefilt = _e794;
    let _e796 = ndotv_7;
    let _e797 = ao;
    let _e801 = rClamped;
    let _e809 = ao;
    specOcc = clamp(((pow((_e796 + _e797), exp2(((-16f * _e801) - 1f))) - 1f) + _e809), 0f, 1f);
    let _e815 = kd_ibl;
    let _e816 = baseLin_4;
    let _e818 = irrad;
    let _e820 = ao;
    let _e822 = specBrdf;
    let _e823 = prefilt;
    let _e825 = specOcc;
    ibl = ((((_e815 * _e816) * _e818) * _e820) + ((_e822 * _e823) * _e825));
    let _e829 = direct;
    let _e832 = ao;
    let _e836 = ibl;
    let _e838 = emLin;
    hdr_1 = (((_e829 * (0.25f + (0.75f * _e832))) + _e836) + (_e838 * 2.4f));
    let _e843 = hdr_1;
    let _e844 = pbrNeutralToneMap(_e843);
    let _e845 = linearToSrgb(_e844);
    lit = _e845;
    let _e848 = ndotv_7;
    xrayFresnel = pow((1f - _e848), 2.2f);
    let _e855 = xrayFresnel;
    xrayAlpha = mix(0.28f, 0.62f, _e855);
    let _e858 = global.uShadingMode;
    if (_e858 == 3i) {
        let _e861 = xrayAlpha;
        let _e862 = texAlpha;
        local_12 = (_e861 * _e862);
    } else {
        let _e864 = texAlpha;
        local_12 = _e864;
    }
    let _e866 = local_12;
    alpha = _e866;
    let _e868 = lit;
    let _e873 = clamp(_e868, vec3(0f), vec3(1f));
    let _e874 = alpha;
    let _e875 = global.uOpacity;
    fragColor = vec4<f32>(_e873.x, _e873.y, _e873.z, (_e874 * _e875));
    return;
}

@fragment
fn main(@location(0) vWorldPos: vec3<f32>, @location(1) vVertNormal: vec3<f32>, @location(2) vColor: vec3<f32>, @location(3) vUv: vec2<f32>, @builtin(front_facing) gl_FrontFacing: bool) -> FragmentOutput {
    vWorldPos_1 = vWorldPos;
    vVertNormal_1 = vVertNormal;
    vColor_1 = vColor;
    vUv_1 = vUv;
    gl_FrontFacing_1 = gl_FrontFacing;
    main_1();
    let _e63 = fragColor;
    return FragmentOutput(_e63);
}
