struct Params {
    uIntensity: f32,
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
var uBloomTexImage: texture_2d<f32>;
var<private> fragColor: vec4<f32>;

fn main_1() {
    var bloomLin: vec3<f32>;
    var mapped: vec3<f32>;
    var srgb: vec3<f32>;

    let _e6 = vUv_1;
    let _e7 = textureSample(uBloomTexImage, texSampler, _e6);
    let _e9 = global.uIntensity;
    bloomLin = (_e7.xyz * _e9);
    let _e12 = bloomLin;
    let _e15 = bloomLin;
    mapped = (_e12 / (vec3(1f) + _e15));
    let _e19 = mapped;
    srgb = pow(max(_e19, vec3(0f)), vec3(0.45454544f));
    let _e29 = srgb;
    fragColor = vec4<f32>(_e29.x, _e29.y, _e29.z, 1f);
    return;
}

@fragment
fn main(@location(0) vUv: vec2<f32>) -> FragmentOutput {
    vUv_1 = vUv;
    main_1();
    let _e13 = fragColor;
    return FragmentOutput(_e13);
}
