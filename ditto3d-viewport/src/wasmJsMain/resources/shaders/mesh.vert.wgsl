struct Params {
    uViewProj: mat4x4<f32>,
}

struct VertexOutput {
    @location(0) vWorldPos: vec3<f32>,
    @location(1) vVertNormal: vec3<f32>,
    @location(2) vColor: vec3<f32>,
    @location(3) vUv: vec2<f32>,
    @builtin(position) gl_Position: vec4<f32>,
}

@group(0) @binding(0)
var<uniform> global: Params;
var<private> aPos_1: vec3<f32>;
var<private> aOctNormal_1: vec2<f32>;
var<private> aColor_1: vec4<f32>;
var<private> aUv0_1: vec2<f32>;
var<private> vWorldPos: vec3<f32>;
var<private> vVertNormal: vec3<f32>;
var<private> vColor: vec3<f32>;
var<private> vUv: vec2<f32>;
var<private> gl_Position: vec4<f32>;

fn decodeOct(e: vec2<f32>) -> vec3<f32> {
    var e_1: vec2<f32>;
    var ny: f32;
    var xz: vec2<f32>;
    var local: f32;
    var local_1: f32;
    var s: vec2<f32>;
    var n: vec3<f32>;
    var len: f32;
    var local_2: vec3<f32>;

    e_1 = e;
    let _e13 = e_1;
    let _e17 = e_1;
    ny = ((1f - abs(_e13.x)) - abs(_e17.y));
    let _e22 = e_1;
    xz = _e22;
    let _e24 = ny;
    if (_e24 < 0f) {
        {
            let _e27 = xz;
            if (_e27.x >= 0f) {
                local = 1f;
            } else {
                local = -1f;
            }
            let _e35 = local;
            let _e36 = xz;
            if (_e36.y >= 0f) {
                local_1 = 1f;
            } else {
                local_1 = -1f;
            }
            let _e44 = local_1;
            s = vec2<f32>(_e35, _e44);
            let _e48 = xz;
            let _e53 = s;
            xz = ((vec2(1f) - abs(_e48.yx)) * _e53);
        }
    }
    let _e55 = xz;
    let _e57 = ny;
    let _e58 = xz;
    n = vec3<f32>(_e55.x, _e57, _e58.y);
    let _e62 = n;
    len = length(_e62);
    let _e65 = len;
    if (_e65 > 0.00001f) {
        let _e68 = n;
        let _e69 = len;
        local_2 = (_e68 / vec3(_e69));
    } else {
        local_2 = vec3<f32>(0f, 1f, 0f);
    }
    let _e77 = local_2;
    return _e77;
}

fn main_1() {
    var clip: vec4<f32>;

    let _e10 = aPos_1;
    vWorldPos = _e10;
    let _e11 = aOctNormal_1;
    let _e12 = decodeOct(_e11);
    vVertNormal = _e12;
    let _e13 = aColor_1;
    var vc = _e13.xyz;
    if (((vc.x > 0.98f) && (vc.y > 0.98f)) && (vc.z > 0.98f)) {
        vc = vec3<f32>(0.71f, 0.72f, 0.74f);
    }
    vColor = vc;
    let _e15 = aUv0_1;
    vUv = _e15;
    let _e16 = global.uViewProj;
    let _e17 = aPos_1;
    clip = (_e16 * vec4<f32>(_e17.x, _e17.y, _e17.z, 1f));
    let _e26 = clip;
    gl_Position = _e26;
    let _e28 = gl_Position;
    let _e30 = gl_Position;
    gl_Position.z = ((_e28.z + _e30.w) * 0.5f);
    return;
}

@vertex
fn main(@location(0) aPos: vec3<f32>, @location(1) aOctNormal: vec2<f32>, @location(2) aColor: vec4<f32>, @location(3) aUv0_: vec2<f32>) -> VertexOutput {
    aPos_1 = aPos;
    aOctNormal_1 = aOctNormal;
    aColor_1 = aColor;
    aUv0_1 = aUv0_;
    main_1();
    let _e27 = vWorldPos;
    let _e29 = vVertNormal;
    let _e31 = vColor;
    let _e33 = vUv;
    let _e35 = gl_Position;
    return VertexOutput(_e27, _e29, _e31, _e33, _e35);
}
