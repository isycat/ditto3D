struct VertParams {
    uViewProj: mat4x4<f32>,
}

struct FragParams {
    uCameraViewDir: vec3<f32>,
    uCameraPos: vec3<f32>,
    uOpacity: f32,
    uCameraOrtho: i32,
    uShadingMode: i32,
    uChannelSolo: i32,
    uHasBaseColor: i32,
    uHasAorm: i32,
    uHasEmissive: i32,
    uHasNormal: i32,
    uHasOpenPbr: i32,
    uUdimGrid: vec2<i32>,
    uDisplacementScale: f32,
}

struct VertexOutput {
    @location(0) vWorldPos: vec3<f32>,
    @location(1) vVertNormal: vec3<f32>,
    @location(2) vColor: vec3<f32>,
    @location(3) vUv: vec2<f32>,
    @location(4) vDispHeight: f32,
    @builtin(position) gl_Position: vec4<f32>,
}

@group(0) @binding(0) var<uniform> global: VertParams;
@group(0) @binding(1) var<uniform> fragParams: FragParams;
@group(0) @binding(3) var uAormTexImage: texture_2d<f32>;
@group(0) @binding(6) var texSampler: sampler;

fn decodeOct(e: vec2<f32>) -> vec3<f32> {
    let ny = 1.0 - abs(e.x) - abs(e.y);
    var xz = e;
    if (ny < 0.0) {
        let sx = select(-1.0, 1.0, xz.x >= 0.0);
        let sy = select(-1.0, 1.0, xz.y >= 0.0);
        xz = (vec2<f32>(1.0) - abs(xz.yx)) * vec2<f32>(sx, sy);
    }
    let n = vec3<f32>(xz.x, ny, xz.y);
    let len = length(n);
    return select(vec3<f32>(0.0, 1.0, 0.0), n / len, len > 1e-5);
}

fn resolveSampleUv(rawUv: vec2<f32>) -> vec2<f32> {
    let uvFlipped = vec2<f32>(rawUv.x, 1.0 - rawUv.y);
    let multiTile = fragParams.uUdimGrid.x > 1i || fragParams.uUdimGrid.y > 1i;
    if (!multiTile) {
        return uvFlipped;
    }
    let gridF = vec2<f32>(f32(fragParams.uUdimGrid.x), f32(fragParams.uUdimGrid.y));
    let tile = clamp(floor(rawUv), vec2<f32>(0.0), gridF - vec2<f32>(1.0));
    let localUv = clamp(rawUv - tile, vec2<f32>(0.0005), vec2<f32>(0.9995));
    return vec2<f32>((tile.x + localUv.x) / gridF.x, 1.0 - (tile.y + localUv.y) / gridF.y);
}

fn heightDelta(h: f32) -> f32 {
    let dh = h - 0.5;
    return select(dh, 0.0, abs(dh) < 0.0025);
}

@vertex
fn main(
    @location(0) aPos: vec3<f32>,
    @location(1) aOctNormal: vec2<f32>,
    @location(2) aColor: vec4<f32>,
    @location(3) aUv0_: vec2<f32>,
) -> VertexOutput {
    let vertNormal = decodeOct(aOctNormal);
    let dispScale = fragParams.uDisplacementScale;
    var dispHeight = 0.5;
    var displacedPos = aPos;
    if (dispScale > 0.0 && fragParams.uHasAorm != 0i) {
        let uvDisp = resolveSampleUv(aUv0_);
        dispHeight = textureSampleLevel(uAormTexImage, texSampler, uvDisp, 0.0).a;
        displacedPos = aPos + vertNormal * (heightDelta(dispHeight) * 2.0 * dispScale);
    }
    var vc = aColor.rgb;
    if (vc.x > 0.98 && vc.y > 0.98 && vc.z > 0.98) {
        vc = vec3<f32>(0.71, 0.72, 0.74);
    }
    var clip = global.uViewProj * vec4<f32>(displacedPos, 1.0);
    clip.z = (clip.z + clip.w) * 0.5;
    return VertexOutput(displacedPos, vertNormal, vc, aUv0_, dispHeight, clip);
}
