struct Params {
    uViewProj: mat4x4<f32>,
    uViewportSize: vec2<f32>,
}

struct VertexOutput {
    @location(0) vCorner: vec2<f32>,
    @location(1) vColor: vec4<f32>,
    @builtin(position) gl_Position: vec4<f32>,
}

@group(0) @binding(0)
var<uniform> global: Params;
var<private> aPos_1: vec3<f32>;
var<private> aCorner_1: vec2<f32>;
var<private> aColor_1: vec4<f32>;
var<private> aSize_1: f32;
var<private> vCorner: vec2<f32>;
var<private> vColor: vec4<f32>;
var<private> gl_Position: vec4<f32>;

fn main_1() {
    var clip: vec4<f32>;
    var pxToNdc: vec2<f32>;

    let _e10 = aCorner_1;
    vCorner = _e10;
    let _e11 = aColor_1;
    vColor = _e11;
    let _e12 = global.uViewProj;
    let _e13 = aPos_1;
    clip = (_e12 * vec4<f32>(_e13.x, _e13.y, _e13.z, 1f));
    let _e22 = clip;
    let _e25 = clip;
    clip.z = (_e22.z - (0.00004f * _e25.w));
    let _e30 = global.uViewportSize;
    pxToNdc = (vec2(2f) / max(_e30, vec2(1f)));
    let _e37 = clip;
    let _e39 = clip;
    let _e41 = aCorner_1;
    let _e42 = aSize_1;
    let _e46 = pxToNdc;
    let _e48 = clip;
    let _e51 = (_e39.xy + (((_e41 * (_e42 * 0.5f)) * _e46) * _e48.w));
    clip.x = _e51.x;
    clip.y = _e51.y;
    let _e57 = clip;
    gl_Position = _e57;
    let _e59 = gl_Position;
    let _e61 = gl_Position;
    gl_Position.z = ((_e59.z + _e61.w) * 0.5f);
    return;
}

@vertex
fn main(@location(0) aPos: vec3<f32>, @location(1) aCorner: vec2<f32>, @location(2) aColor: vec4<f32>, @location(3) aSize: f32) -> VertexOutput {
    aPos_1 = aPos;
    aCorner_1 = aCorner;
    aColor_1 = aColor;
    aSize_1 = aSize;
    main_1();
    let _e25 = vCorner;
    let _e27 = vColor;
    let _e29 = gl_Position;
    return VertexOutput(_e25, _e27, _e29);
}
