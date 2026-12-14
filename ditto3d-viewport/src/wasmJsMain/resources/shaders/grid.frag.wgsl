struct Params {
    uEye: vec3<f32>,
    uFwd: vec3<f32>,
    uRight: vec3<f32>,
    uUp: vec3<f32>,
    uHalfSize: vec2<f32>,
    uOrtho: i32,
    uDistance: f32,
    uMinorStep: f32,
    uFadeRadius: f32,
    uCenterXZ: vec2<f32>,
    uViewProj: mat4x4<f32>,
    uLineColor: vec3<f32>,
    uAxisXColor: vec3<f32>,
    uAxisZColor: vec3<f32>,
}

struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
    @builtin(frag_depth) gl_FragDepth: f32,
}

@group(0) @binding(1)
var<uniform> global: Params;
var<private> vNdc_1: vec2<f32>;
var<private> fragColor: vec4<f32>;
var<private> gl_FragDepth: f32;

fn gridRingAlpha(pos: vec2<f32>, fw: vec2<f32>, stepSize: f32, ringFade: f32) -> f32 {
    var pos_1: vec2<f32>;
    var fw_1: vec2<f32>;
    var stepSize_1: f32;
    var ringFade_1: f32;
    var maxFw: f32;
    var aa: f32;
    var majorStep: f32;
    var minorDist: vec2<f32>;
    var majorDist: vec2<f32>;
    var covMinor: f32;
    var covMajor: f32;
    var aMinor: f32;
    var aMajor: f32;

    pos_1 = pos;
    fw_1 = fw;
    stepSize_1 = stepSize;
    ringFade_1 = ringFade;
    let _e38 = fw_1;
    let _e40 = fw_1;
    maxFw = max(_e38.x, _e40.y);
    let _e45 = maxFw;
    let _e46 = stepSize_1;
    aa = clamp((1f - (((_e45 / _e46) - 0.14f) / 0.36f)), 0f, 1f);
    let _e57 = aa;
    if (_e57 <= 0.001f) {
        return 0f;
    }
    let _e61 = stepSize_1;
    majorStep = (_e61 * 5f);
    let _e65 = pos_1;
    let _e66 = stepSize_1;
    let _e77 = stepSize_1;
    minorDist = (abs((fract(((_e65 / vec2(_e66)) + vec2(0.5f))) - vec2(0.5f))) * _e77);
    let _e80 = pos_1;
    let _e81 = majorStep;
    let _e92 = majorStep;
    majorDist = (abs((fract(((_e80 / vec2(_e81)) + vec2(0.5f))) - vec2(0.5f))) * _e92);
    let _e96 = minorDist;
    let _e98 = fw_1;
    let _e105 = minorDist;
    let _e107 = fw_1;
    covMinor = clamp(max((1f - (_e96.x / (_e98.x * 1.15f))), (1f - (_e105.y / (_e107.y * 1.15f)))), 0f, 1f);
    let _e119 = majorDist;
    let _e121 = fw_1;
    let _e128 = majorDist;
    let _e130 = fw_1;
    covMajor = clamp(max((1f - (_e119.x / (_e121.x * 1.35f))), (1f - (_e128.y / (_e130.y * 1.35f)))), 0f, 1f);
    let _e141 = covMinor;
    let _e144 = aa;
    let _e146 = ringFade_1;
    aMinor = (((_e141 * 0.16f) * _e144) * _e146);
    let _e149 = covMajor;
    let _e152 = aa;
    let _e154 = ringFade_1;
    aMajor = (((_e149 * 0.32f) * _e152) * _e154);
    let _e157 = aMinor;
    let _e158 = aMajor;
    return max(_e157, _e158);
}

fn main_1() {
    var s: vec2<f32>;
    var local: vec3<f32>;
    var ro: vec3<f32>;
    var local_1: vec3<f32>;
    var rd: vec3<f32>;
    var t: f32;
    var worldPos: vec3<f32>;
    var clip: vec4<f32>;
    var ndcZ: f32;
    var dXZ: vec2<f32>;
    var distSq: f32;
    var r0_: f32;
    var r1_: f32;
    var r2_: f32;
    var f0_: f32;
    var f1_: f32;
    var f2_: f32;
    var fw_2: vec2<f32>;
    var a0_: f32;
    var a1_: f32;
    var a2_: f32;
    var alpha: f32;
    var col: vec3<f32>;
    var covX: f32;
    var covZ: f32;
    var aX: f32;
    var aZ: f32;

    let _e30 = vNdc_1;
    let _e31 = global.uHalfSize;
    s = (_e30 * _e31);
    let _e34 = global.uOrtho;
    if (_e34 != 0i) {
        let _e37 = global.uEye;
        let _e38 = global.uRight;
        let _e39 = s;
        let _e41 = global.uDistance;
        let _e45 = global.uUp;
        let _e46 = s;
        let _e48 = global.uDistance;
        local = ((_e37 + (_e38 * (_e39.x * _e41))) + (_e45 * (_e46.y * _e48)));
    } else {
        let _e52 = global.uEye;
        local = _e52;
    }
    let _e54 = local;
    ro = _e54;
    let _e56 = global.uOrtho;
    if (_e56 != 0i) {
        let _e59 = global.uFwd;
        local_1 = _e59;
    } else {
        let _e60 = global.uFwd;
        let _e61 = global.uRight;
        let _e62 = s;
        let _e66 = global.uUp;
        let _e67 = s;
        local_1 = ((_e60 + (_e61 * _e62.x)) + (_e66 * _e67.y));
    }
    let _e72 = local_1;
    rd = _e72;
    let _e74 = rd;
    if (abs(_e74.y) < 0.00001f) {
        discard;
    }
    let _e79 = ro;
    let _e82 = rd;
    t = (-(_e79.y) / _e82.y);
    let _e86 = t;
    if (_e86 <= 0f) {
        discard;
    }
    let _e89 = ro;
    let _e90 = rd;
    let _e91 = t;
    worldPos = (_e89 + (_e90 * _e91));
    let _e95 = global.uViewProj;
    let _e96 = worldPos;
    clip = (_e95 * vec4<f32>(_e96.x, _e96.y, _e96.z, 1f));
    let _e104 = clip;
    if (_e104.w <= 0.0001f) {
        discard;
    }
    let _e108 = clip;
    let _e110 = clip;
    ndcZ = (_e108.z / _e110.w);
    let _e115 = ndcZ;
    gl_FragDepth = clamp(((_e115 * 0.5f) + 0.5f), 0f, 1f);
    let _e123 = worldPos;
    let _e125 = global.uCenterXZ;
    dXZ = (_e123.xz - _e125);
    let _e128 = dXZ;
    let _e129 = dXZ;
    distSq = dot(_e128, _e129);
    let _e132 = global.uFadeRadius;
    r0_ = max(_e132, 1f);
    let _e136 = r0_;
    r1_ = (_e136 * 5f);
    let _e140 = r0_;
    r2_ = (_e140 * 25f);
    let _e144 = distSq;
    let _e146 = r0_;
    let _e147 = r0_;
    f0_ = exp((-(_e144) / (_e146 * _e147)));
    let _e152 = distSq;
    let _e154 = r1_;
    let _e155 = r1_;
    f1_ = exp((-(_e152) / (_e154 * _e155)));
    let _e160 = distSq;
    let _e162 = r2_;
    let _e163 = r2_;
    f2_ = exp((-(_e160) / (_e162 * _e163)));
    let _e168 = f2_;
    if (_e168 < 0.01f) {
        discard;
    }
    let _e171 = worldPos;
    let _e173 = fwidth(_e171.xz);
    fw_2 = max(_e173, vec2(0.00001f));
    let _e178 = worldPos;
    let _e180 = fw_2;
    let _e181 = global.uMinorStep;
    let _e182 = f0_;
    let _e183 = gridRingAlpha(_e178.xz, _e180, _e181, _e182);
    a0_ = _e183;
    let _e185 = worldPos;
    let _e187 = fw_2;
    let _e188 = global.uMinorStep;
    let _e191 = f1_;
    let _e192 = gridRingAlpha(_e185.xz, _e187, (_e188 * 5f), _e191);
    a1_ = _e192;
    let _e194 = worldPos;
    let _e196 = fw_2;
    let _e197 = global.uMinorStep;
    let _e200 = f2_;
    let _e201 = gridRingAlpha(_e194.xz, _e196, (_e197 * 25f), _e200);
    a2_ = _e201;
    let _e203 = a0_;
    let _e204 = a1_;
    let _e205 = a2_;
    alpha = max(_e203, max(_e204, _e205));
    let _e209 = global.uLineColor;
    col = _e209;
    let _e212 = worldPos;
    let _e215 = fw_2;
    covX = clamp((1f - (abs(_e212.z) / (_e215.y * 1.55f))), 0f, 1f);
    let _e226 = worldPos;
    let _e229 = fw_2;
    covZ = clamp((1f - (abs(_e226.x) / (_e229.x * 1.55f))), 0f, 1f);
    let _e239 = covX;
    let _e242 = f2_;
    aX = ((_e239 * 0.85f) * _e242);
    let _e245 = covZ;
    let _e248 = f2_;
    aZ = ((_e245 * 0.85f) * _e248);
    let _e251 = aX;
    let _e252 = alpha;
    if (_e251 > _e252) {
        {
            let _e254 = global.uAxisXColor;
            col = _e254;
            let _e255 = aX;
            alpha = _e255;
        }
    }
    let _e256 = aZ;
    let _e257 = alpha;
    if (_e256 > _e257) {
        {
            let _e259 = global.uAxisZColor;
            col = _e259;
            let _e260 = aZ;
            alpha = _e260;
        }
    }
    let _e261 = alpha;
    if (_e261 < 0.01f) {
        discard;
    }
    let _e264 = col;
    let _e265 = alpha;
    fragColor = vec4<f32>(_e264.x, _e264.y, _e264.z, _e265);
    return;
}

@fragment
fn main(@location(0) vNdc: vec2<f32>) -> FragmentOutput {
    vNdc_1 = vNdc;
    main_1();
    let _e35 = fragColor;
    let _e37 = gl_FragDepth;
    return FragmentOutput(_e35, _e37);
}
