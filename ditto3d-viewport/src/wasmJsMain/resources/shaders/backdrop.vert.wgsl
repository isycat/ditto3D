struct VertexOutput {
    @location(0) vUv: vec2<f32>,
    @builtin(position) gl_Position: vec4<f32>,
}

const POS: array<vec2<f32>, 3> = array<vec2<f32>, 3>(vec2<f32>(-1f, -1f), vec2<f32>(3f, -1f), vec2<f32>(-1f, 3f));

var<private> vUv: vec2<f32>;
var<private> gl_VertexIndex_1: u32;
var<private> gl_Position: vec4<f32>;

fn main_1() {
    var local: array<vec2<f32>, 3> = POS;
    var p: vec2<f32>;

    let _e3 = gl_VertexIndex_1;
    let _e7 = local[_e3];
    p = _e7;
    let _e9 = p;
    vUv = ((_e9 * vec2<f32>(0.5f, -0.5f)) + vec2(0.5f));
    let _e19 = p;
    gl_Position = vec4<f32>(_e19.x, _e19.y, 0.9999f, 1f);
    let _e26 = gl_Position;
    let _e28 = gl_Position;
    gl_Position.z = ((_e26.z + _e28.w) * 0.5f);
    return;
}

@vertex
fn main(@builtin(vertex_index) gl_VertexIndex: u32) -> VertexOutput {
    gl_VertexIndex_1 = gl_VertexIndex;
    main_1();
    let _e7 = vUv;
    let _e9 = gl_Position;
    return VertexOutput(_e7, _e9);
}
