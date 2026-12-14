struct Params {
    uCameraViewDir: vec3<f32>,
    uCullBackfaces: i32,
}

struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
}

@group(0) @binding(1)
var<uniform> global: Params;
var<private> vNormal_1: vec3<f32>;
var<private> vColor_1: vec4<f32>;
var<private> fragColor: vec4<f32>;

fn main_1() {
    let _e7 = vColor_1;
    fragColor = _e7;
    return;
}

@fragment
fn main(@location(0) vNormal: vec3<f32>, @location(1) vColor: vec4<f32>) -> FragmentOutput {
    vNormal_1 = vNormal;
    vColor_1 = vColor;
    main_1();
    let _e15 = fragColor;
    return FragmentOutput(_e15);
}
