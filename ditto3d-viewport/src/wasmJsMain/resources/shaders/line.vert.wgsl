struct Params {
    uViewProj: mat4x4<f32>,
}

struct VertexOutput {
    @location(0) vColor: vec4<f32>,
    @builtin(position) gl_Position: vec4<f32>,
}

@group(0) @binding(0)
var<uniform> global: Params;
var<private> aPos_1: vec3<f32>;
var<private> aColor_1: vec4<f32>;
var<private> vColor: vec4<f32>;
var<private> gl_Position: vec4<f32>;

fn main_1() {
    var clip: vec4<f32>;

    let _e5 = aColor_1;
    vColor = _e5;
    let _e6 = global.uViewProj;
    let _e7 = aPos_1;
    clip = (_e6 * vec4<f32>(_e7.x, _e7.y, _e7.z, 1f));
    let _e16 = clip;
    let _e19 = clip;
    clip.z = (_e16.z - (0.00012f * _e19.w));
    let _e24 = clip;
    gl_Position = _e24;
    let _e26 = gl_Position;
    let _e28 = gl_Position;
    gl_Position.z = ((_e26.z + _e28.w) * 0.5f);
    return;
}

@vertex
fn main(@location(0) aPos: vec3<f32>, @location(1) aColor: vec4<f32>) -> VertexOutput {
    aPos_1 = aPos;
    aColor_1 = aColor;
    main_1();
    let _e13 = vColor;
    let _e15 = gl_Position;
    return VertexOutput(_e13, _e15);
}
