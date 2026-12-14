struct Params {
    uHasEmissive: i32,
    uUdimGrid: vec2<f32>,
}

struct FragmentOutput {
    @location(0) fragColor: vec4<f32>,
}

@group(0) @binding(6)
var texSampler: sampler;
@group(0) @binding(1)
var<uniform> global: Params;
var<private> vUv_1: vec2<f32>;
@group(0) @binding(2)
var uEmissiveTexImage: texture_2d<f32>;
var<private> fragColor: vec4<f32>;

fn main_1() {
    var uv: vec2<f32>;
    var emSrgb: vec3<f32>;
    var emLin: vec3<f32>;
    var lum: f32;
    var soft: f32;

    let _e8 = global.uHasEmissive;
    if (_e8 == 0i) {
        {
            fragColor = vec4<f32>(0f, 0f, 0f, 1f);
            return;
        }
    }
    let _e16 = vUv_1;
    let _e18 = global.uUdimGrid;
    let _e22 = vUv_1;
    let _e24 = global.uUdimGrid;
    uv = vec2<f32>((_e16.x / _e18.x), (1f - (_e22.y / _e24.y)));
    let _e30 = uv;
    let _e31 = textureSample(uEmissiveTexImage, texSampler, _e30);
    emSrgb = _e31.xyz;
    let _e34 = emSrgb;
    emLin = pow(max(_e34, vec3(0f)), vec3(2.2f));
    let _e42 = emLin;
    lum = dot(_e42, vec3<f32>(0.2126f, 0.7152f, 0.0722f));
    let _e51 = lum;
    soft = smoothstep(0.04f, 0.25f, _e51);
    let _e54 = emLin;
    let _e55 = soft;
    let _e58 = ((_e54 * _e55) * 1.45f);
    fragColor = vec4<f32>(_e58.x, _e58.y, _e58.z, 1f);
    return;
}

@fragment
fn main(@location(0) vUv: vec2<f32>) -> FragmentOutput {
    vUv_1 = vUv;
    main_1();
    let _e15 = fragColor;
    return FragmentOutput(_e15);
}
