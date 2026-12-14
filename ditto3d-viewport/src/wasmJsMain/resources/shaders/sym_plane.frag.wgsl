struct Params {
    uCameraViewDir: vec3<f32>,
}

struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
}

@group(0) @binding(1)
var<uniform> global: Params;
var<private> vNormal_1: vec3<f32>;
var<private> vPlaneUv_1: vec2<f32>;
var<private> vColor_1: vec4<f32>;
var<private> fragColor: vec4<f32>;

fn main_1() {
    var r: f32;
    var edgeFade: f32;
    var ndv: f32;
    var fresnel: f32;
    var bandA: f32;
    var bandB: f32;
    var sheen: f32;
    var spine: f32;
    var mirrorTint: vec3<f32>;
    var alpha: f32;

    let _e6 = vPlaneUv_1;
    r = length(_e6);
    let _e11 = r;
    edgeFade = smoothstep(1f, 0.28f, _e11);
    let _e14 = edgeFade;
    if (_e14 < 0.004f) {
        discard;
    }
    let _e17 = vNormal_1;
    let _e19 = global.uCameraViewDir;
    ndv = abs(dot(normalize(_e17), normalize(_e19)));
    let _e25 = ndv;
    fresnel = pow((1f - clamp(_e25, 0f, 1f)), 2.1f);
    let _e35 = vPlaneUv_1;
    let _e39 = vPlaneUv_1;
    bandA = smoothstep(0.62f, 0.96f, ((sin((((_e35.x * 2.2f) + (_e39.y * 1.7f)) * 3.14159f)) * 0.5f) + 0.5f));
    let _e55 = vPlaneUv_1;
    let _e59 = vPlaneUv_1;
    bandB = smoothstep(0.84f, 0.99f, ((sin(((((_e55.x * 4.8f) + (_e59.y * 3.6f)) + 0.7f) * 3.14159f)) * 0.5f) + 0.5f));
    let _e75 = bandA;
    let _e78 = bandB;
    sheen = ((_e75 * 0.18f) + (_e78 * 0.2f));
    let _e83 = vPlaneUv_1;
    let _e86 = vPlaneUv_1;
    spine = (exp((-(min(abs(_e83.x), abs(_e86.y))) * 22f)) * 0.12f);
    let _e97 = vColor_1;
    let _e103 = fresnel;
    let _e106 = sheen;
    mirrorTint = mix(_e97.xyz, vec3<f32>(0.9f, 0.95f, 1f), vec3(clamp(((_e103 * 0.55f) + (_e106 * 0.95f)), 0f, 0.85f)));
    let _e116 = vColor_1;
    let _e118 = fresnel;
    let _e122 = sheen;
    let _e126 = spine;
    let _e128 = edgeFade;
    alpha = ((((_e116.w + (_e118 * 0.14f)) + (_e122 * 0.18f)) + _e126) * _e128);
    let _e131 = mirrorTint;
    let _e132 = alpha;
    fragColor = vec4<f32>(_e131.x, _e131.y, _e131.z, clamp(_e132, 0f, 0.55f));
    return;
}

@fragment
fn main(@location(0) vNormal: vec3<f32>, @location(1) vPlaneUv: vec2<f32>, @location(2) vColor: vec4<f32>) -> FragmentOutput {
    vNormal_1 = vNormal;
    vPlaneUv_1 = vPlaneUv;
    vColor_1 = vColor;
    main_1();
    let _e17 = fragColor;
    return FragmentOutput(_e17);
}
