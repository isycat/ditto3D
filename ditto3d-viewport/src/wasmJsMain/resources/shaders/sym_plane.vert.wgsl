struct Params {
    uViewProj: mat4x4<f32>,
}

struct VertexOutput {
    @location(0) vNormal: vec3<f32>,
    @location(1) vPlaneUv: vec2<f32>,
    @location(2) vColor: vec4<f32>,
    @builtin(position) gl_Position: vec4<f32>,
}

@group(0) @binding(0)
var<uniform> global: Params;
var<private> aPos_1: vec3<f32>;
var<private> aNormal_1: vec3<f32>;
var<private> aPlaneUv_1: vec2<f32>;
var<private> aColor_1: vec4<f32>;
var<private> vNormal: vec3<f32>;
var<private> vPlaneUv: vec2<f32>;
var<private> vColor: vec4<f32>;
var<private> gl_Position: vec4<f32>;

fn main_1() {
    var clip: vec4<f32>;

    let _e9 = aNormal_1;
    vNormal = _e9;
    let _e10 = aPlaneUv_1;
    vPlaneUv = _e10;
    let _e11 = aColor_1;
    vColor = _e11;
    let _e12 = global.uViewProj;
    let _e13 = aPos_1;
    clip = (_e12 * vec4<f32>(_e13.x, _e13.y, _e13.z, 1f));
    let _e22 = clip;
    gl_Position = _e22;
    let _e24 = gl_Position;
    let _e26 = gl_Position;
    gl_Position.z = ((_e24.z + _e26.w) * 0.5f);
    return;
}

@vertex
fn main(@location(0) aPos: vec3<f32>, @location(1) aNormal: vec3<f32>, @location(2) aPlaneUv: vec2<f32>, @location(3) aColor: vec4<f32>) -> VertexOutput {
    aPos_1 = aPos;
    aNormal_1 = aNormal;
    aPlaneUv_1 = aPlaneUv;
    aColor_1 = aColor;
    main_1();
    let _e25 = vNormal;
    let _e27 = vPlaneUv;
    let _e29 = vColor;
    let _e31 = gl_Position;
    return VertexOutput(_e25, _e27, _e29, _e31);
}
