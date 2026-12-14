struct Params {
    uTexelSize: vec2<f32>,
    uOutlineColor: vec3<f32>,
}

struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
}

@group(0) @binding(6)
var texSampler: sampler;
@group(0) @binding(1)
var<uniform> global: Params;
var<private> vUv_1: vec2<f32>;
@group(0) @binding(2)
var uMaskTexImage: texture_2d<f32>;
var<private> fragColor: vec4<f32>;

fn diag4_(radius: f32) -> f32 {
    var radius_1: f32;
    var d: vec2<f32>;
    var a: f32;
    var b: f32;

    radius_1 = radius;
    let _e10 = global.uTexelSize;
    let _e11 = radius_1;
    d = (_e10 * _e11);
    let _e14 = vUv_1;
    let _e15 = d;
    let _e17 = textureSample(uMaskTexImage, texSampler, (_e14 + _e15));
    let _e19 = vUv_1;
    let _e20 = d;
    let _e22 = textureSample(uMaskTexImage, texSampler, (_e19 - _e20));
    a = max(_e17.x, _e22.x);
    let _e26 = vUv_1;
    let _e27 = d;
    let _e29 = d;
    let _e34 = textureSample(uMaskTexImage, texSampler, (_e26 + vec2<f32>(_e27.x, -(_e29.y))));
    let _e36 = vUv_1;
    let _e37 = d;
    let _e40 = d;
    let _e44 = textureSample(uMaskTexImage, texSampler, (_e36 + vec2<f32>(-(_e37.x), _e40.y)));
    b = max(_e34.x, _e44.x);
    let _e48 = a;
    let _e49 = b;
    return max(_e48, _e49);
}

fn main_1() {
    var inner: f32;
    var outer: f32;

    let _e8 = vUv_1;
    let _e9 = textureSample(uMaskTexImage, texSampler, _e8);
    if (_e9.x > 0.5f) {
        discard;
    }
    let _e14 = diag4_(0.75f);
    inner = _e14;
    let _e16 = inner;
    if (_e16 > 0.2f) {
        {
            let _e19 = global.uOutlineColor;
            fragColor = vec4<f32>(_e19.x, _e19.y, _e19.z, 0.95f);
            return;
        }
    }
    let _e26 = diag4_(1.65f);
    outer = _e26;
    let _e28 = outer;
    if (_e28 <= 0.1f) {
        discard;
    }
    let _e31 = global.uOutlineColor;
    fragColor = vec4<f32>(_e31.x, _e31.y, _e31.z, 0.45f);
    return;
}

@fragment
fn main(@location(0) vUv: vec2<f32>) -> FragmentOutput {
    vUv_1 = vUv;
    main_1();
    let _e15 = fragColor;
    return FragmentOutput(_e15);
}
