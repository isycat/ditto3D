struct Params {
    uTopColor: vec3<f32>,
    uBottomColor: vec3<f32>,
}

struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
}

@group(0) @binding(1)
var<uniform> global: Params;
var<private> vUv_1: vec2<f32>;
var<private> fragColor: vec4<f32>;

fn main_1() {
    let _e6 = global.uTopColor;
    let _e7 = global.uBottomColor;
    let _e8 = vUv_1;
    let _e14 = mix(_e6, _e7, vec3(clamp(_e8.y, 0f, 1f)));
    fragColor = vec4<f32>(_e14.x, _e14.y, _e14.z, 1f);
    return;
}

@fragment
fn main(@location(0) vUv: vec2<f32>) -> FragmentOutput {
    vUv_1 = vUv;
    main_1();
    let _e11 = fragColor;
    return FragmentOutput(_e11);
}
