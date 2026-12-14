struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
}

var<private> vCorner_1: vec2<f32>;
var<private> vColor_1: vec4<f32>;
var<private> fragColor: vec4<f32>;

fn main_1() {
    var r: f32;
    var edge: f32;
    var border: f32;
    var rgb: vec3<f32>;

    let _e3 = vCorner_1;
    r = length(_e3);
    let _e6 = r;
    if (_e6 > 1f) {
        discard;
    }
    let _e11 = r;
    edge = smoothstep(1f, 0.68f, _e11);
    let _e16 = r;
    border = smoothstep(0.6f, 0.88f, _e16);
    let _e19 = vColor_1;
    let _e21 = vColor_1;
    let _e25 = border;
    rgb = mix(_e19.xyz, (_e21.xyz * 0.25f), vec3((_e25 * 0.65f)));
    let _e31 = rgb;
    let _e32 = vColor_1;
    let _e34 = edge;
    fragColor = vec4<f32>(_e31.x, _e31.y, _e31.z, (_e32.w * _e34));
    return;
}

@fragment
fn main(@location(0) vCorner: vec2<f32>, @location(1) vColor: vec4<f32>) -> FragmentOutput {
    vCorner_1 = vCorner;
    vColor_1 = vColor;
    main_1();
    let _e11 = fragColor;
    return FragmentOutput(_e11);
}
