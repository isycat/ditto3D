struct Params {
    uStep: vec2<f32>,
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
var uSourceTexImage: texture_2d<f32>;
var<private> fragColor: vec4<f32>;

fn main_1() {
    var sum: vec3<f32>;

    let _e6 = vUv_1;
    let _e7 = textureSample(uSourceTexImage, texSampler, _e6);
    sum = (_e7.xyz * 0.22702703f);
    let _e12 = sum;
    let _e13 = vUv_1;
    let _e14 = global.uStep;
    let _e18 = textureSample(uSourceTexImage, texSampler, (_e13 + (_e14 * 1.3846154f)));
    sum = (_e12 + (_e18.xyz * 0.31621623f));
    let _e23 = sum;
    let _e24 = vUv_1;
    let _e25 = global.uStep;
    let _e29 = textureSample(uSourceTexImage, texSampler, (_e24 - (_e25 * 1.3846154f)));
    sum = (_e23 + (_e29.xyz * 0.31621623f));
    let _e34 = sum;
    let _e35 = vUv_1;
    let _e36 = global.uStep;
    let _e40 = textureSample(uSourceTexImage, texSampler, (_e35 + (_e36 * 3.2307692f)));
    sum = (_e34 + (_e40.xyz * 0.07027027f));
    let _e45 = sum;
    let _e46 = vUv_1;
    let _e47 = global.uStep;
    let _e51 = textureSample(uSourceTexImage, texSampler, (_e46 - (_e47 * 3.2307692f)));
    sum = (_e45 + (_e51.xyz * 0.07027027f));
    let _e56 = sum;
    fragColor = vec4<f32>(_e56.x, _e56.y, _e56.z, 1f);
    return;
}

@fragment
fn main(@location(0) vUv: vec2<f32>) -> FragmentOutput {
    vUv_1 = vUv;
    main_1();
    let _e13 = fragColor;
    return FragmentOutput(_e13);
}
