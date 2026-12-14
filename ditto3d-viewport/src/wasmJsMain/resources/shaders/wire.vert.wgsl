struct Params {
    uViewProj: mat4x4<f32>,
}

struct VertexOutput {
    @location(0) vNormal: vec3<f32>,
    @location(1) vColor: vec4<f32>,
    @builtin(position) gl_Position: vec4<f32>,
}

@group(0) @binding(0)
var<uniform> global: Params;
var<private> aPos_1: vec3<f32>;
var<private> aNormal_1: vec3<f32>;
var<private> aColor_1: vec4<f32>;
var<private> vNormal: vec3<f32>;
var<private> vColor: vec4<f32>;
var<private> gl_Position: vec4<f32>;

fn main_1() {
    var clip: vec4<f32>;

    let _e7 = aNormal_1;
    vNormal = _e7;
    let _e8 = aColor_1;
    vColor = _e8;
    let _e9 = global.uViewProj;
    let _e10 = aPos_1;
    clip = (_e9 * vec4<f32>(_e10.x, _e10.y, _e10.z, 1f));
    let _e19 = clip;
    let _e22 = clip;
    clip.z = (_e19.z - (0.000045f * _e22.w));
    let _e27 = clip;
    gl_Position = _e27;
    let _e29 = gl_Position;
    let _e31 = gl_Position;
    gl_Position.z = ((_e29.z + _e31.w) * 0.5f);
    return;
}

@vertex
fn main(@location(0) aPos: vec3<f32>, @location(1) aNormal: vec3<f32>, @location(2) aColor: vec4<f32>) -> VertexOutput {
    aPos_1 = aPos;
    aNormal_1 = aNormal;
    aColor_1 = aColor;
    main_1();
    let _e19 = vNormal;
    let _e21 = vColor;
    let _e23 = gl_Position;
    return VertexOutput(_e19, _e21, _e23);
}
