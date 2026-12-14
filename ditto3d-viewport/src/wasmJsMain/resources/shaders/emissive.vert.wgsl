struct Params {
    uViewProj: mat4x4<f32>,
}

struct VertexOutput {
    @location(0) vUv: vec2<f32>,
    @builtin(position) gl_Position: vec4<f32>,
}

@group(0) @binding(0)
var<uniform> global: Params;
var<private> aPos_1: vec3<f32>;
var<private> aUv_1: vec2<f32>;
var<private> vUv: vec2<f32>;
var<private> gl_Position: vec4<f32>;

fn main_1() {
    let _e5 = aUv_1;
    vUv = _e5;
    let _e7 = global.uViewProj;
    let _e8 = aPos_1;
    gl_Position = (_e7 * vec4<f32>(_e8.x, _e8.y, _e8.z, 1f));
    let _e16 = gl_Position;
    let _e18 = gl_Position;
    gl_Position.z = ((_e16.z + _e18.w) * 0.5f);
    return;
}

@vertex
fn main(@location(0) aPos: vec3<f32>, @location(3) aUv: vec2<f32>) -> VertexOutput {
    aPos_1 = aPos;
    aUv_1 = aUv;
    main_1();
    let _e13 = vUv;
    let _e15 = gl_Position;
    return VertexOutput(_e13, _e15);
}
