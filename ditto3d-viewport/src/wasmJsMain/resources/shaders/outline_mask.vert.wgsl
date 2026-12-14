struct Params {
    uViewProj: mat4x4<f32>,
}

struct VertexOutput {
    @builtin(position) gl_Position: vec4<f32>,
}

@group(0) @binding(0)
var<uniform> global: Params;
var<private> aPos_1: vec3<f32>;
var<private> gl_Position: vec4<f32>;

fn main_1() {
    var clip: vec4<f32>;

    let _e3 = global.uViewProj;
    let _e4 = aPos_1;
    clip = (_e3 * vec4<f32>(_e4.x, _e4.y, _e4.z, 1f));
    let _e13 = clip;
    gl_Position = _e13;
    let _e15 = gl_Position;
    let _e17 = gl_Position;
    gl_Position.z = ((_e15.z + _e17.w) * 0.5f);
    return;
}

@vertex
fn main(@location(0) aPos: vec3<f32>) -> VertexOutput {
    aPos_1 = aPos;
    main_1();
    let _e7 = gl_Position;
    return VertexOutput(_e7);
}
