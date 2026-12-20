package com.isycat.ditto3d.viewport

import org.lwjgl.opengl.GL20.GL_COMPILE_STATUS
import org.lwjgl.opengl.GL20.GL_FRAGMENT_SHADER
import org.lwjgl.opengl.GL20.GL_LINK_STATUS
import org.lwjgl.opengl.GL20.GL_VERTEX_SHADER
import org.lwjgl.opengl.GL20.glAttachShader
import org.lwjgl.opengl.GL20.glCompileShader
import org.lwjgl.opengl.GL20.glCreateProgram
import org.lwjgl.opengl.GL20.glCreateShader
import org.lwjgl.opengl.GL20.glDeleteShader
import org.lwjgl.opengl.GL20.glGetProgramInfoLog
import org.lwjgl.opengl.GL20.glGetProgrami
import org.lwjgl.opengl.GL20.glGetShaderInfoLog
import org.lwjgl.opengl.GL20.glGetShaderi
import org.lwjgl.opengl.GL20.glLinkProgram
import org.lwjgl.opengl.GL20.glShaderSource

/**
 * GLSL 330 Core shaders for ditto3D's hardware GPU viewport:
 * - Theme-driven backdrop reading `EditorColors.window` (zero hardcoded purple/navy RGB)
 * - Studio PBR shader reading 48-byte `DmMoonshineVertex48` layout with multi-slot textures
 * - Analytical `fwidth` 3-ring world-ground grid matching dittoCAD's `Grid.kt`, depth-tested
 * - 3D overlay line shader for sculpt brush ring, selection highlights, and wireframe edges
 */
internal object GpuViewportShaders {
    fun compileProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GL_FRAGMENT_SHADER, fragSrc)
        val prog = glCreateProgram()
        glAttachShader(prog, vs)
        glAttachShader(prog, fs)
        glLinkProgram(prog)
        glDeleteShader(vs)
        glDeleteShader(fs)
        check(glGetProgrami(prog, GL_LINK_STATUS) != 0) {
            "GLSL link failed: ${glGetProgramInfoLog(prog)}"
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = glCreateShader(type)
        glShaderSource(id, src)
        glCompileShader(id)
        check(glGetShaderi(id, GL_COMPILE_STATUS) != 0) {
            "GLSL compile failed: ${glGetShaderInfoLog(id)}"
        }
        return id
    }

    const val BACKDROP_VERT: String = """
        #version 330 core
        const vec2 POS[3] = vec2[3](vec2(-1.0, -1.0), vec2(3.0, -1.0), vec2(-1.0, 3.0));
        out vec2 vUv;
        void main() {
            vec2 p = POS[gl_VertexID];
            vUv = p * 0.5 + 0.5;
            gl_Position = vec4(p, 0.9999, 1.0);
        }
    """

    const val BACKDROP_FRAG: String = """
        #version 330 core
        in vec2 vUv;
        uniform vec3 uTopColor;
        uniform vec3 uBottomColor;
        out vec4 fragColor;
        void main() {
            fragColor = vec4(mix(uTopColor, uBottomColor, clamp(vUv.y, 0.0, 1.0)), 1.0);
        }
    """

    // Flips clip-space Y so the GL framebuffer aligns top-down with Skia without CPU flipping.
    const val MESH_VERT: String = """
        #version 330 core
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec2 aOctNormal;
        layout(location = 2) in vec4 aColor;
        layout(location = 3) in vec2 aUv0;

        uniform mat4 uViewProj;
        uniform sampler2D uAormTex;
        uniform int uHasAorm;
        uniform ivec2 uUdimGrid;
        uniform float uDisplacementScale;

        out vec3 vWorldPos;
        out vec3 vVertNormal;
        out vec3 vColor;
        out vec2 vUv;
        out float vDispHeight;

        // Y-fold octahedral decoding matching `zig/math.zig::packOctahedral` and `moonshine.render.MeshData`.
        vec3 decodeOct(vec2 e) {
            float ny = 1.0 - abs(e.x) - abs(e.y);
            vec2 xz = e;
            if (ny < 0.0) {
                vec2 s = vec2(xz.x >= 0.0 ? 1.0 : -1.0, xz.y >= 0.0 ? 1.0 : -1.0);
                xz = (1.0 - abs(xz.yx)) * s;
            }
            vec3 n = vec3(xz.x, ny, xz.y);
            float len = length(n);
            return len > 1e-5 ? n / len : vec3(0.0, 1.0, 0.0);
        }

        vec2 resolveSampleUv(vec2 rawUv) {
            vec2 uvFlipped = vec2(rawUv.x, 1.0 - rawUv.y);
            if (uUdimGrid.x <= 1 && uUdimGrid.y <= 1) return uvFlipped;
            vec2 gridF = vec2(float(uUdimGrid.x), float(uUdimGrid.y));
            vec2 tile = clamp(floor(rawUv), vec2(0.0), gridF - vec2(1.0));
            vec2 localUv = clamp(rawUv - tile, vec2(0.0005), vec2(0.9995));
            return vec2((tile.x + localUv.x) / gridF.x, 1.0 - (tile.y + localUv.y) / gridF.y);
        }

        void main() {
            vec3 vertN = decodeOct(aOctNormal);
            float dispH = 0.5;
            vec3 displacedPos = aPos;
            if (uDisplacementScale > 0.0 && uHasAorm != 0) {
                dispH = textureLod(uAormTex, resolveSampleUv(aUv0), 0.0).a;
                float dh = dispH - 0.5;
                if (abs(dh) >= 0.0025) {
                    displacedPos = aPos + vertN * (dh * 2.0 * uDisplacementScale);
                }
            }
            vWorldPos = displacedPos;
            vVertNormal = vertN;
            // Resolve default clay before interpolation so partial masks cannot form a white rim.
            vec3 vc = aColor.rgb;
            if (vc.r > 0.98 && vc.g > 0.98 && vc.b > 0.98) {
                vc = vec3(0.71, 0.72, 0.74);
            }
            vColor = vc;
            vUv = aUv0;
            vDispHeight = dispH;
            vec4 clip = uViewProj * vec4(displacedPos, 1.0);
            clip.y = -clip.y;
            gl_Position = clip;
        }
    """

    const val MESH_FRAG: String = MESH_FRAG_SOURCE

    val OUTLINE_MASK_VERT: String get() = GpuOverlayShaderSources.OUTLINE_MASK_VERT
    val OUTLINE_MASK_FRAG: String get() = GpuOverlayShaderSources.OUTLINE_MASK_FRAG
    val OUTLINE_COMP_FRAG: String get() = GpuOverlayShaderSources.OUTLINE_COMP_FRAG
    val GRID_VERT: String get() = GpuOverlayShaderSources.GRID_VERT
    val GRID_FRAG: String get() = GpuOverlayShaderSources.GRID_FRAG
    val LINE_VERT: String get() = GpuOverlayShaderSources.LINE_VERT
    val LINE_FRAG: String get() = GpuOverlayShaderSources.LINE_FRAG
    val WIRE_VERT: String get() = GpuOverlayShaderSources.WIRE_VERT
    val WIRE_FRAG: String get() = GpuOverlayShaderSources.WIRE_FRAG
    val POINT_VERT: String get() = GpuOverlayShaderSources.POINT_VERT
    val POINT_FRAG: String get() = GpuOverlayShaderSources.POINT_FRAG
    val SYM_PLANE_VERT: String get() = GpuOverlayShaderSources.SYM_PLANE_VERT
    val SYM_PLANE_FRAG: String get() = GpuOverlayShaderSources.SYM_PLANE_FRAG
}

private object GpuOverlayShaderSources {
    const val OUTLINE_MASK_VERT: String = """
        #version 330 core
        layout(location = 0) in vec3 aPos;
        uniform mat4 uViewProj;
        void main() {
            vec4 clip = uViewProj * vec4(aPos, 1.0);
            clip.y = -clip.y;
            gl_Position = clip;
        }
    """

    const val OUTLINE_MASK_FRAG: String = """
        #version 330 core
        out float maskVal;
        void main() {
            maskVal = 1.0;
        }
    """

    // Crisp crisp anti-aliased silhouette outline around selected objects (zero interior tint).
    // Uses 4-tap bilinear diagonal probes with early-out inside AABB-scissored bounds for ~20x lower fragment cost.
    const val OUTLINE_COMP_FRAG: String = """
        #version 330 core
        in vec2 vUv;
        uniform sampler2D uMaskTex;
        uniform vec2 uTexelSize;
        uniform vec3 uOutlineColor;
        out vec4 fragColor;

        float diag4(float radius) {
            vec2 d = uTexelSize * radius;
            float a = max(texture(uMaskTex, vUv + d).r, texture(uMaskTex, vUv - d).r);
            float b = max(texture(uMaskTex, vUv + vec2(d.x, -d.y)).r, texture(uMaskTex, vUv + vec2(-d.x, d.y)).r);
            return max(a, b);
        }

        void main() {
            if (texture(uMaskTex, vUv).r > 0.5) discard;
            float inner = diag4(0.75);
            if (inner > 0.20) {
                fragColor = vec4(uOutlineColor, 0.95);
                return;
            }
            float outer = diag4(1.65);
            if (outer <= 0.10) discard;
            fragColor = vec4(uOutlineColor, 0.45);
        }
    """

    const val GRID_VERT: String = """
        #version 330 core
        const vec2 POS[3] = vec2[3](vec2(-1.0, -1.0), vec2(3.0, -1.0), vec2(-1.0, 3.0));
        out vec2 vNdc;
        void main() {
            vec2 p = POS[gl_VertexID];
            vNdc = vec2(p.x, -p.y);
            gl_Position = vec4(p, 0.0, 1.0);
        }
    """

    // Depth-tested 3-ring adaptive ground grid matching dittoCAD's Grid.kt (1/2/5 * 10^n, 0.16/0.32 alphas).
    const val GRID_FRAG: String = """
        #version 330 core
        in vec2 vNdc;

        uniform vec3 uEye;
        uniform vec3 uFwd;
        uniform vec3 uRight;
        uniform vec3 uUp;
        uniform vec2 uHalfSize;
        uniform int uOrtho;
        uniform float uDistance;
        uniform float uMinorStep;
        uniform float uFadeRadius;
        uniform vec2 uCenterXZ;
        uniform mat4 uViewProj;
        uniform vec3 uLineColor;
        uniform vec3 uAxisXColor;
        uniform vec3 uAxisZColor;

        out vec4 fragColor;

        float gridRingAlpha(vec2 pos, vec2 fw, float stepSize, float ringFade) {
            float maxFw = max(fw.x, fw.y);
            float aa = clamp(1.0 - (maxFw / stepSize - 0.14) / 0.36, 0.0, 1.0);
            if (aa <= 0.001) return 0.0;
            float majorStep = stepSize * 5.0;
            vec2 minorDist = abs(fract(pos / stepSize + 0.5) - 0.5) * stepSize;
            vec2 majorDist = abs(fract(pos / majorStep + 0.5) - 0.5) * majorStep;
            float covMinor = clamp(max(1.0 - minorDist.x / (fw.x * 1.15), 1.0 - minorDist.y / (fw.y * 1.15)), 0.0, 1.0);
            float covMajor = clamp(max(1.0 - majorDist.x / (fw.x * 1.35), 1.0 - majorDist.y / (fw.y * 1.35)), 0.0, 1.0);
            float aMinor = covMinor * 0.16 * aa * ringFade;
            float aMajor = covMajor * 0.32 * aa * ringFade;
            return max(aMinor, aMajor);
        }

        void main() {
            vec2 s = vNdc * uHalfSize;
            vec3 ro = uOrtho != 0 ? (uEye + uRight * (s.x * uDistance) + uUp * (s.y * uDistance)) : uEye;
            vec3 rd = uOrtho != 0 ? uFwd : (uFwd + uRight * s.x + uUp * s.y);
            if (abs(rd.y) < 1e-5) discard;
            float t = -ro.y / rd.y;
            if (t <= 0.0) discard;

            vec3 worldPos = ro + rd * t;
            vec4 clip = uViewProj * vec4(worldPos, 1.0);
            if (clip.w <= 1e-4) discard;
            float ndcZ = clip.z / clip.w;
            gl_FragDepth = clamp(ndcZ * 0.5 + 0.5, 0.0, 1.0);

            vec2 dXZ = worldPos.xz - uCenterXZ;
            float distSq = dot(dXZ, dXZ);
            float r0 = max(uFadeRadius, 1.0);
            float r1 = r0 * 5.0;
            float r2 = r0 * 25.0;
            float f0 = exp(-distSq / (r0 * r0));
            float f1 = exp(-distSq / (r1 * r1));
            float f2 = exp(-distSq / (r2 * r2));
            if (f2 < 0.01) discard;

            vec2 fw = max(fwidth(worldPos.xz), vec2(1e-5));
            float a0 = gridRingAlpha(worldPos.xz, fw, uMinorStep, f0);
            float a1 = gridRingAlpha(worldPos.xz, fw, uMinorStep * 5.0, f1);
            float a2 = gridRingAlpha(worldPos.xz, fw, uMinorStep * 25.0, f2);
            float alpha = max(a0, max(a1, a2));
            vec3 col = uLineColor;

            float covX = clamp(1.0 - abs(worldPos.z) / (fw.y * 1.55), 0.0, 1.0);
            float covZ = clamp(1.0 - abs(worldPos.x) / (fw.x * 1.55), 0.0, 1.0);
            float aX = covX * 0.85 * f2;
            float aZ = covZ * 0.85 * f2;
            if (aX > alpha) { col = uAxisXColor; alpha = aX; }
            if (aZ > alpha) { col = uAxisZColor; alpha = aZ; }
            if (alpha < 0.01) discard;
            fragColor = vec4(col, alpha);
        }
    """

    const val LINE_VERT: String = """
        #version 330 core
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec4 aColor;
        uniform mat4 uViewProj;
        out vec4 vColor;
        void main() {
            vColor = aColor;
            vec4 clip = uViewProj * vec4(aPos, 1.0);
            clip.y = -clip.y;
            clip.z -= 0.00012 * clip.w;
            gl_Position = clip;
        }
    """

    const val LINE_FRAG: String = """
        #version 330 core
        in vec4 vColor;
        out vec4 fragColor;
        void main() {
            fragColor = vColor;
        }
    """

    // Wireframe overlay shader: relies on hardware Z-buffer + solid-pass glPolygonOffset(2,2) with minimal clip bias
    // so front-facing sculpted edges & vertices never vanish while back-side edges stay cleanly occluded at any zoom.
    const val WIRE_VERT: String = """
        #version 330 core
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec3 aNormal;
        layout(location = 2) in vec4 aColor;
        uniform mat4 uViewProj;
        out vec3 vNormal;
        out vec4 vColor;
        void main() {
            vNormal = aNormal;
            vColor = aColor;
            vec4 clip = uViewProj * vec4(aPos, 1.0);
            clip.y = -clip.y;
            clip.z -= 0.000045 * clip.w;
            gl_Position = clip;
        }
    """

    const val WIRE_FRAG: String = """
        #version 330 core
        in vec3 vNormal;
        in vec4 vColor;
        uniform vec3 uCameraViewDir;
        uniform int uCullBackfaces;
        out vec4 fragColor;
        void main() {
            fragColor = vColor;
        }
    """

    // Circular 2D screen-space vertex dot shader (GL_POINTS) replacing hairy 3D crosses.
    // Screen-space circular billboard quad vertex dots (GL_TRIANGLES — works identically on OpenGL Core,
    // Compatibility Profile / Skiko DirectGL, Vulkan, Metal, and WebGPU without GL_POINT_SPRITE!).
    const val POINT_VERT: String = """
        #version 330 core
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec2 aCorner;
        layout(location = 2) in vec4 aColor;
        layout(location = 3) in float aSize;
        uniform mat4 uViewProj;
        uniform vec2 uViewportSize;
        out vec2 vCorner;
        out vec4 vColor;
        void main() {
            vCorner = aCorner;
            vColor = aColor;
            vec4 clip = uViewProj * vec4(aPos, 1.0);
            clip.y = -clip.y;
            clip.z -= 0.00004 * clip.w;
            vec2 pxToNdc = 2.0 / max(uViewportSize, vec2(1.0));
            clip.xy += aCorner * (aSize * 0.5) * pxToNdc * clip.w;
            gl_Position = clip;
        }
    """

    const val POINT_FRAG: String = """
        #version 330 core
        in vec2 vCorner;
        in vec4 vColor;
        out vec4 fragColor;
        void main() {
            float r = length(vCorner);
            if (r > 1.0) discard;
            float edge = smoothstep(1.0, 0.68, r);
            float border = smoothstep(0.60, 0.88, r);
            vec3 rgb = mix(vColor.rgb, vColor.rgb * 0.25, border * 0.65);
            fragColor = vec4(rgb, vColor.a * edge);
        }
    """

    // Depth-tested soft-edged translucent mirror-glass symmetry plane shader that cuts cleanly through 3D meshes.
    const val SYM_PLANE_VERT: String = """
        #version 330 core
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec3 aNormal;
        layout(location = 2) in vec2 aPlaneUv;
        layout(location = 3) in vec4 aColor;
        uniform mat4 uViewProj;
        out vec3 vNormal;
        out vec2 vPlaneUv;
        out vec4 vColor;
        void main() {
            vNormal = aNormal;
            vPlaneUv = aPlaneUv;
            vColor = aColor;
            vec4 clip = uViewProj * vec4(aPos, 1.0);
            clip.y = -clip.y;
            gl_Position = clip;
        }
    """

    const val SYM_PLANE_FRAG: String = """
        #version 330 core
        in vec3 vNormal;
        in vec2 vPlaneUv;
        in vec4 vColor;
        uniform vec3 uCameraViewDir;
        out vec4 fragColor;
        void main() {
            float r = length(vPlaneUv);
            float edgeFade = smoothstep(1.0, 0.28, r);
            if (edgeFade < 0.004) discard;
            float ndv = abs(dot(normalize(vNormal), normalize(uCameraViewDir)));
            float fresnel = pow(1.0 - clamp(ndv, 0.0, 1.0), 2.1);
            float bandA = smoothstep(0.62, 0.96, sin((vPlaneUv.x * 2.2 + vPlaneUv.y * 1.7) * 3.14159) * 0.5 + 0.5);
            float bandB = smoothstep(0.84, 0.99, sin((vPlaneUv.x * 4.8 + vPlaneUv.y * 3.6 + 0.7) * 3.14159) * 0.5 + 0.5);
            float sheen = bandA * 0.18 + bandB * 0.20;
            float spine = exp(-min(abs(vPlaneUv.x), abs(vPlaneUv.y)) * 22.0) * 0.12;
            vec3 mirrorTint = mix(vColor.rgb, vec3(0.90, 0.95, 1.0), clamp(fresnel * 0.55 + sheen * 0.95, 0.0, 0.85));
            float alpha = (vColor.a + fresnel * 0.14 + sheen * 0.18 + spine) * edgeFade;
            fragColor = vec4(mirrorTint, clamp(alpha, 0.0, 0.55));
        }
    """
}

private const val MESH_FRAG_SOURCE: String = """
        #version 330 core
        in vec3 vWorldPos;
        in vec3 vVertNormal;
        in vec3 vColor;
        in vec2 vUv;
        in float vDispHeight;

        uniform vec3 uCameraViewDir;
        uniform vec3 uCameraRight;
        uniform vec3 uCameraUp;
        uniform vec3 uCameraPos;
        uniform int uCameraOrtho;
        uniform int uShadingMode;
        uniform int uChannelSolo;
        uniform int uHasBaseColor;
        uniform int uHasAorm;
        uniform int uHasEmissive;
        uniform int uHasNormal;
        uniform int uHasOpenPbr;
        uniform ivec2 uUdimGrid;
        uniform float uDisplacementScale;
        uniform sampler2D uBaseColorTex;
        uniform sampler2D uAormTex;
        uniform sampler2D uEmissiveTex;
        uniform sampler2D uNormalTex;
        uniform sampler2D uOpenPbrTex;

        out vec4 fragColor;

        vec3 perturbNormal(vec3 N, vec3 pos, vec2 duv1, vec2 duv2, vec3 mapN) {
            vec3 dp1 = dFdx(pos);
            // clip.y is flipped in MESH_VERT so dFdy points down; negate dp2 and duv2 to match right-handed screen space.
            vec3 dp2 = -dFdy(pos);
            vec2 duv2Up = -duv2;
            vec3 dp2perp = cross(dp2, N);
            vec3 dp1perp = cross(N, dp1);
            vec3 T = dp2perp * duv1.x + dp1perp * duv2Up.x;
            vec3 B = dp2perp * duv1.y + dp1perp * duv2Up.y;
            float invmax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-8);
            float signP = dot(N, cross(dp1, dp2)) < 0.0 ? -1.0 : 1.0;
            float scale = signP * invmax;
            mat3 TBN = mat3(T * scale, B * scale, N);
            return normalize(TBN * mapN);
        }

        vec3 srgbToLinear(vec3 c) {
            vec3 lo = c / 12.92;
            vec3 hi = pow((c + 0.055) / 1.055, vec3(2.4));
            return mix(lo, hi, step(vec3(0.04045), c));
        }

        vec3 linearToSrgb(vec3 c) {
            c = max(c, vec3(0.0));
            vec3 lo = c * 12.92;
            vec3 hi = 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055;
            return mix(lo, hi, step(vec3(0.0031308), c));
        }

        // Khronos PBR Neutral tone mapper (preserves exact OpenPBR albedo hues with smooth highlight roll-off).
        vec3 pbrNeutralToneMap(vec3 color) {
            const float startCompression = 0.8 - 0.04;
            const float desaturation = 0.15;
            float x = min(color.r, min(color.g, color.b));
            float offset = x < 0.08 ? x - 6.25 * x * x : 0.04;
            color -= offset;
            float peak = max(color.r, max(color.g, color.b));
            if (peak < startCompression) return color;
            float d = 1.0 - startCompression;
            float newPeak = 1.0 - d * d / (peak + d - startCompression);
            color *= newPeak / peak;
            float g = 1.0 - 1.0 / (desaturation * (peak - newPeak) + 1.0);
            return mix(color, vec3(newPeak), g);
        }

        // OpenPBR Surface v1.0 GGX NDF, Smith height-correlated visibility, per-channel F82-tint
        // conductor Fresnel, Kulla-Conty/Turquin multi-scatter compensation, and EON diffuse BRDF.
        float D_GGX(float ndoth, float a2) {
            float d = (ndoth * a2 - ndoth) * ndoth + 1.0;
            return a2 / (3.14159265 * d * d + 1e-7);
        }

        float V_SmithGGXCorrelated(float ndotv, float ndotl, float a2) {
            float gv = ndotl * sqrt(ndotv * ndotv * (1.0 - a2) + a2);
            float gl = ndotv * sqrt(ndotl * ndotl * (1.0 - a2) + a2);
            return 0.5 / max(gv + gl, 1e-5);
        }

        // OpenPBR Surface v1.0 F82-tint Fresnel (Hoffman 2019 / OpenPBR spec sec. 5.2):
        // exact Schlick dielectric for metal=0, per-channel F82 grazing dip for conductors.
        vec3 F_OpenPbr(float vdotH, vec3 f0, float metal) {
            float mu = clamp(vdotH, 0.0, 1.0);
            float u = 1.0 - mu;
            float u2 = u * u;
            float u5 = u2 * u2 * u;
            vec3 schlick = f0 + (vec3(1.0) - f0) * u5;
            if (metal <= 1e-4) return schlick;
            const float muBar = 1.0 / 7.0;
            const float invDenom = 1.0 / (muBar * pow(1.0 - muBar, 6.0));
            vec3 f82Tint = mix(vec3(0.92), f0, 0.35);
            vec3 fBar = f0 + (vec3(1.0) - f0) * pow(1.0 - muBar, 5.0);
            vec3 b = fBar * (vec3(1.0) - f82Tint) * invDenom;
            vec3 conductor = clamp(schlick - b * mu * (u5 * u), vec3(0.0), vec3(1.0));
            return mix(schlick, conductor, metal);
        }

        // OpenPBR Surface v1.0 EON (Energy-Preserving Oren-Nayar, Portsmouth & Andersson 2024).
        float evalEonDiffuse(float ndotl, float ndotv, float vdotl, float rough) {
            const float invPi = 0.318309886;
            const float c1 = 0.5 - 2.0 / (3.0 * 3.14159265);
            const float c2 = 2.0 / 3.0 - 28.0 / (15.0 * 3.14159265);
            float s = vdotl - ndotl * ndotv;
            float stinv = s > 0.0 ? s / max(max(ndotl, ndotv), 1e-4) : s;
            float af = 1.0 / (1.0 + c1 * rough);
            float fSs = invPi * af * (1.0 + rough * stinv);
            float gL = c1 * (ndotl - ndotl * ndotl) + c2 * rough * (ndotl * ndotl - ndotl * ndotl * ndotl);
            float gV = c1 * (ndotv - ndotv * ndotv) + c2 * rough * (ndotv * ndotv - ndotv * ndotv * ndotv);
            float eAvg = af * (1.0 + (c2 / 3.0) * rough);
            float fMs = invPi * max(0.0, 1.0 - af * (1.0 + rough * gL)) * max(0.0, 1.0 - af * (1.0 + rough * gV)) / max(1.0 - eAvg, 1e-4);
            return max(fSs + fMs * 0.25, 0.0);
        }

        vec2 envBRDFApprox(float rough, float ndotv) {
            const vec4 c0 = vec4(-1.0, -0.0275, -0.572, 0.022);
            const vec4 c1 = vec4(1.0, 0.0425, 1.04, -0.04);
            vec4 r = rough * c0 + c1;
            float a004 = min(r.x * r.x, exp2(-9.28 * ndotv)) * r.x + r.y;
            return vec2(-1.04, 1.04) * a004 + r.zw;
        }

        float D_Charlie(float ndoth, float rough) {
            float r = clamp(rough, 0.08, 1.0);
            float invR = 1.0 / (r * r);
            float sin2h = max(1.0 - ndoth * ndoth, 0.0078125);
            return (2.0 + invR) * pow(sin2h, invR * 0.5) / (2.0 * 3.14159265);
        }

        float V_Neubelt(float ndotv, float ndotl) {
            return 1.0 / max(4.0 * (ndotl + ndotv - ndotl * ndotv), 1e-4);
        }

        vec3 evalOpenPbrLight(
            vec3 N,
            vec3 V,
            vec3 L,
            vec3 radiance,
            vec3 baseLin,
            float rough,
            float metal,
            float coatW,
            float coatR,
            float fuzzW,
            float sssW
        ) {
            float rawNdotL = dot(N, L);
            float ndotl = max(rawNdotL, 0.0);
            float ndotv = max(dot(N, V), 1e-4);

            // OpenPBR §6.4.2 internal reflection coat darkening (coat IOR = 1.5 -> K_r = 0.5733).
            float kR = 0.573333;
            vec3 baseDark = baseLin * (1.0 - kR) / max(vec3(1.0) - kR * baseLin, vec3(1e-3));
            vec3 baseUnder = mix(baseLin, baseDark, coatW * 0.85);

            vec3 slab = vec3(0.0);
            if (ndotl > 1e-5) {
                vec3 H = normalize(V + L);
                float ndoth = max(dot(N, H), 0.0);
                float vdoth = max(dot(V, H), 0.0);
                float r = clamp(rough, 0.045, 1.0);
                float a = r * r;
                float a2 = a * a;
                vec3 f0 = mix(vec3(0.04), baseUnder, metal);
                vec3 F = F_OpenPbr(vdoth, f0, metal);
                float D = D_GGX(ndoth, a2);
                float Vis = V_SmithGGXCorrelated(ndotv, ndotl, a2);
                vec2 abV = envBRDFApprox(r, ndotv);
                vec2 abL = envBRDFApprox(r, ndotl);
                float eSs = clamp(abV.x + abV.y, 0.08, 1.0);
                vec3 multiScatter = 1.0 + f0 * (1.0 / eSs - 1.0);
                vec3 spec = (D * Vis) * F * multiScatter;
                vec3 eSpecV = clamp(f0 * abV.x + vec3(abV.y), vec3(0.0), vec3(1.0));
                vec3 eSpecL = clamp(f0 * abL.x + vec3(abL.y), vec3(0.0), vec3(1.0));
                vec3 kd = (vec3(1.0) - max(eSpecV, eSpecL)) * (1.0 - metal);
                vec3 eonDiff = kd * baseUnder * evalEonDiffuse(ndotl, ndotv, dot(V, L), r) * ndotl;
                vec3 baseDirect = eonDiff * (1.0 - sssW) + spec * ndotl;

                if (coatW > 1e-4) {
                    float cr = clamp(coatR, 0.045, 1.0);
                    float ca = cr * cr;
                    float ca2 = ca * ca;
                    float u = 1.0 - vdoth;
                    float u2 = u * u;
                    float fCoat = 0.04 + 0.96 * (u2 * u2 * u);
                    float coatSpec = D_GGX(ndoth, ca2) * V_SmithGGXCorrelated(ndotv, ndotl, ca2) * fCoat;
                    slab = baseDirect * (1.0 - coatW * fCoat) + vec3(coatW * coatSpec * ndotl);
                } else {
                    slab = baseDirect;
                }

                if (fuzzW > 1e-4) {
                    vec3 fuzzCol = mix(vec3(1.0), baseLin * 0.65 + vec3(0.35), 0.35);
                    float eFuzz = clamp(0.18 + 0.55 * pow(1.0 - ndotv, 2.2), 0.0, 0.85);
                    float fuzzBrdf = D_Charlie(ndoth, 0.5) * V_Neubelt(ndotv, ndotl);
                    slab = slab * (1.0 - fuzzW * eFuzz) + fuzzCol * (fuzzW * fuzzBrdf * ndotl);
                }
            }

            if (sssW > 1e-4 && metal < 0.999) {
                float wrap = 0.55 * sssW;
                float ndotlWrap = clamp((rawNdotL + wrap) / ((1.0 + wrap) * (1.0 + wrap)), 0.0, 1.0);
                vec3 sssTint = mix(baseUnder, pow(max(baseUnder, vec3(1e-4)), vec3(0.75)) * vec3(1.18, 0.86, 0.74), 0.55);
                float back = pow(clamp(dot(V, -L), 0.0, 1.0), 3.0) * 0.25 * sssW;
                float coatAtt = 1.0 - coatW * 0.04;
                vec3 sssContrib = (1.0 - metal) * sssW * coatAtt * sssTint * (ndotlWrap * 0.318309886 + back * 0.318309886);
                slab += sssContrib;
            }
            return slab * radiance;
        }

        const vec3 STUDIO_SOFT1_DIR = vec3(0.5517, 0.7222, 0.4213);
        const vec3 STUDIO_SOFT2_DIR = vec3(-0.7014, 0.3808, -0.6012);
        const vec3 KEY_LIGHT_DIR = vec3(0.5767, 0.6596, 0.4797);
        const vec3 FILL_LIGHT_DIR = vec3(-0.6801, 0.2800, -0.6781);
        const vec3 RIM_LIGHT_DIR = vec3(-0.1800, 0.5200, -0.8350);

        vec3 evalStudioDome(vec3 dir) {
            float y = clamp(dir.y * 0.5 + 0.5, 0.0, 1.0);
            vec3 ground = vec3(0.04, 0.042, 0.048);
            vec3 horizon = vec3(0.28, 0.29, 0.32);
            vec3 zenith = vec3(0.56, 0.58, 0.64);
            float sy = smoothstep(0.0, 1.0, y);
            float horizGlow = exp(-dir.y * dir.y * 5.0);
            return mix(ground, zenith, sy) + (horizon - 0.5 * (ground + zenith)) * horizGlow;
        }

        vec3 evalStudioIrradiance(vec3 n) {
            vec3 env = evalStudioDome(n);
            float s1 = max(dot(n, STUDIO_SOFT1_DIR), 0.0);
            float s2 = max(dot(n, STUDIO_SOFT2_DIR), 0.0);
            return env + vec3(0.95, 0.94, 0.92) * (s1 * 0.062) + vec3(0.45, 0.49, 0.58) * (s2 * 0.041);
        }

        vec3 evalStudioIbl(vec3 dir, vec3 n, float rough) {
            vec3 env = evalStudioDome(dir);
            // Studio overhead + side softboxes filtered by GGX roughness; at rough=1 converges strictly to irradiance(n).
            float invR = clamp(1.0 - rough, 0.0, 1.0);
            float softFade = invR * invR;
            float lobePow = mix(1.5, 48.0, softFade);
            float soft1 = pow(max(dot(dir, STUDIO_SOFT1_DIR), 0.0), lobePow);
            float soft2 = pow(max(dot(dir, STUDIO_SOFT2_DIR), 0.0), max(1.0, lobePow * 0.5));
            vec3 specEnv = env + vec3(0.95, 0.94, 0.92) * (soft1 * 1.35 * softFade)
                               + vec3(0.45, 0.49, 0.58) * (soft2 * 0.65 * softFade);
            return mix(evalStudioIrradiance(n), specEnv, invR);
        }

        vec3 evalViewSpaceMatcap(vec3 n, vec3 viewDir, vec3 baseLin) {
            vec3 vn = normalize(vec3(dot(n, uCameraRight), dot(n, uCameraUp), max(dot(n, viewDir), 0.0)));
            float key = max(dot(vn, normalize(vec3(-0.35, 0.55, 0.76))), 0.0);
            float fill = max(dot(vn, normalize(vec3(0.65, -0.25, 0.71))), 0.0);
            float rim = pow(clamp(1.0 - vn.z, 0.0, 1.0), 2.5);
            float spec = pow(max(dot(vn, normalize(vec3(-0.22, 0.42, 0.88))), 0.0), 28.0);
            vec3 diffuseLight = vec3(0.24) + vec3(0.88, 0.87, 0.86) * key + vec3(0.26, 0.28, 0.32) * fill;
            vec3 hdr = baseLin * diffuseLight + vec3(0.18) * spec + baseLin * rim * 0.32;
            return linearToSrgb(pbrNeutralToneMap(hdr));
        }

        vec2 parallaxOcclusionUv(
            vec2 sampleUv,
            vec2 tileMin,
            vec2 tileMax,
            bool multiTile,
            vec2 gridF,
            vec3 n,
            vec3 viewDir,
            vec3 dp1,
            vec3 dp2,
            vec2 gradX,
            vec2 gradY,
            float baseH,
            float dispScale
        ) {
            float ndv = dot(n, viewDir);
            if (ndv <= 0.05) return sampleUv;
            vec3 vTan = viewDir - n * ndv;
            vec3 deltaP = vTan * (2.0 * dispScale / max(ndv, 0.25));
            float area = dot(n, cross(dp1, dp2));
            if (abs(area) <= 1e-18) return sampleUv;
            vec3 dp2perp = cross(dp2, n);
            vec3 dp1perp = cross(n, dp1);
            float a = dot(dp2perp, deltaP) / area;
            float b = dot(dp1perp, deltaP) / area;
            vec2 maxShift = vec2(0.04) / gridF;
            vec2 uvSpan = clamp(a * gradX + b * gradY, -maxShift, maxShift);
            if (dot(uvSpan, uvSpan) <= 1e-12) return sampleUv;

            float hi = 1.0;
            vec2 hiUv = sampleUv + uvSpan * (hi - baseH);
            if (multiTile) hiUv = clamp(hiUv, tileMin, tileMax);
            float hHi = textureLod(uAormTex, hiUv, 0.0).a;
            if (hHi >= hi) return hiUv;
            float lo = 0.0;
            float hLo = hHi;
            for (int i = 1; i <= 8; i++) {
                float cur = max(1.0 - float(i) * 0.125, 0.0);
                vec2 curUv = sampleUv + uvSpan * (cur - baseH);
                if (multiTile) curUv = clamp(curUv, tileMin, tileMax);
                float hCur = textureLod(uAormTex, curUv, 0.0).a;
                if (hCur >= cur) {
                    lo = cur;
                    hLo = hCur;
                    break;
                }
                hi = cur;
                hHi = hCur;
            }
            for (int r = 0; r < 2; r++) {
                float mid = 0.5 * (lo + hi);
                vec2 midUv = sampleUv + uvSpan * (mid - baseH);
                if (multiTile) midUv = clamp(midUv, tileMin, tileMax);
                float hMid = textureLod(uAormTex, midUv, 0.0).a;
                if (hMid >= mid) {
                    lo = mid;
                    hLo = hMid;
                } else {
                    hi = mid;
                    hHi = hMid;
                }
            }
            float dLo = max(hLo - lo, 0.0);
            float dHi = max(hi - hHi, 0.0);
            float t = dLo / max(dLo + dHi, 1e-6);
            vec2 shifted = sampleUv + uvSpan * (mix(lo, hi, t) - baseH);
            return multiTile ? clamp(shifted, tileMin, tileMax) : shifted;
        }

        void main() {
            float vertNormLen = length(vVertNormal);
            vec3 n;
            if (vertNormLen > 0.2) {
                n = vVertNormal / vertNormLen;
            } else {
                // clip.y is flipped in MESH_VERT, so dFdy is negated relative to standard OpenGL screen space.
                vec3 faceN = cross(dFdy(vWorldPos), dFdx(vWorldPos));
                float faceLen = length(faceN);
                n = faceLen > 1e-8 ? faceN / faceLen : vec3(0.0, 1.0, 0.0);
            }
            vec3 viewDir = uCameraOrtho != 0 ? normalize(uCameraViewDir) : normalize(uCameraPos - vWorldPos);
            // clip.y is negated in MESH_VERT (odd reflection), so true back-faces have gl_FrontFacing == true.
            // Only flip n for genuine back-faces pointing away from the camera (e.g. undersides of open sheets),
            // NEVER grazing silhouette back-face slivers of closed meshes (where dot(n, viewDir) ~ 0) or they
            // would flip into the key light and create bright 1px dots along dark silhouettes!
            float rawNdotV = dot(n, viewDir);
            if (gl_FrontFacing && rawNdotV < -0.25) {
                n = -n;
                rawNdotV = -rawNdotV;
            }
            float ndotv = max(0.0, rawNdotV);

            vec3 base = vColor;
            float texAlpha = 1.0;
            float ao = 1.0;
            float rough = 0.48;
            float metal = 0.0;
            float heightVal = 0.5;
            vec3 emissive = vec3(0.0);

            vec2 uvFlipped = vec2(vUv.x, 1.0 - vUv.y);
            bool multiTile = uUdimGrid.x > 1 || uUdimGrid.y > 1;
            vec2 uv = uvFlipped;
            vec2 duv1 = dFdx(uvFlipped);
            vec2 duv2 = dFdy(uvFlipped);
            vec2 gradX = duv1;
            vec2 gradY = duv2;
            vec2 gridF = vec2(1.0);
            vec2 tileMin = vec2(0.0);
            vec2 tileMax = vec2(1.0);
            if (multiTile) {
                gridF = vec2(float(uUdimGrid.x), float(uUdimGrid.y));
                vec2 tile = clamp(floor(vUv), vec2(0.0), gridF - vec2(1.0));
                vec2 localUv = clamp(vUv - tile, vec2(0.0005), vec2(0.9995));
                uv = vec2((tile.x + localUv.x) / gridF.x, 1.0 - (tile.y + localUv.y) / gridF.y);
                gradX = duv1 / gridF;
                gradY = duv2 / gridF;
                tileMin = vec2((tile.x + 0.0005) / gridF.x, 1.0 - (tile.y + 0.9995) / gridF.y);
                tileMax = vec2((tile.x + 0.9995) / gridF.x, 1.0 - (tile.y + 0.0005) / gridF.y);
            }
            if (uDisplacementScale > 0.0 && uHasAorm != 0 && uChannelSolo == 0 && uShadingMode == 0) {
                uv = parallaxOcclusionUv(
                    uv,
                    tileMin,
                    tileMax,
                    multiTile,
                    gridF,
                    n,
                    viewDir,
                    dFdx(vWorldPos),
                    dFdy(vWorldPos),
                    gradX,
                    gradY,
                    vDispHeight,
                    uDisplacementScale
                );
            }
            if (uHasBaseColor != 0) {
                vec4 baseSample = textureGrad(uBaseColorTex, uv, gradX, gradY);
                base = baseSample.rgb;
                texAlpha = baseSample.a;
            }
            if (uHasAorm != 0) {
                vec4 aorm = textureGrad(uAormTex, uv, gradX, gradY);
                ao = aorm.r;
                rough = aorm.g;
                metal = aorm.b;
                heightVal = aorm.a;
            }
            if (uHasEmissive != 0) {
                emissive = textureGrad(uEmissiveTex, uv, gradX, gradY).rgb;
            }
            if (uHasNormal != 0) {
                vec3 mapN = textureGrad(uNormalTex, uv, gradX, gradY).rgb * 2.0 - 1.0;
                if (dot(mapN.xy, mapN.xy) > 1e-4) {
                    n = perturbNormal(n, vWorldPos, duv1, duv2, mapN);
                    ndotv = max(0.0, dot(n, viewDir));
                }
            }

            if (uChannelSolo == 1) { fragColor = vec4(base, 1.0); return; }
            if (uChannelSolo == 2) { fragColor = vec4(n * 0.5 + 0.5, 1.0); return; }
            if (uChannelSolo == 3) { fragColor = vec4(vec3(rough), 1.0); return; }
            if (uChannelSolo == 4) { fragColor = vec4(vec3(metal), 1.0); return; }
            if (uChannelSolo == 5) { fragColor = vec4(vec3(ao), 1.0); return; }
            if (uChannelSolo == 6) { fragColor = vec4(emissive, 1.0); return; }
            if (uChannelSolo == 7) { fragColor = vec4(vec3(heightVal), 1.0); return; }
            if (uChannelSolo == 8) { fragColor = vec4(vec3(texAlpha), 1.0); return; }

            vec3 baseLin = srgbToLinear(base);
            if (texAlpha < 0.01) discard;
            float coatW = 0.0;
            float coatR = 0.1;
            float fuzzW = 0.0;
            float sssW = 0.0;
            if (uHasOpenPbr != 0) {
                vec4 op = multiTile ? textureGrad(uOpenPbrTex, uv, gradX, gradY) : texture(uOpenPbrTex, uv);
                coatW = clamp(op.r, 0.0, 1.0);
                coatR = clamp(op.g, 0.045, 1.0);
                fuzzW = clamp(op.b, 0.0, 1.0);
                sssW = clamp(op.a, 0.0, 1.0);
            }
            if (uShadingMode == 1) {
                vec3 matcapLit = evalViewSpaceMatcap(n, viewDir, baseLin);
                fragColor = vec4(clamp(matcapLit, 0.0, 1.0), texAlpha);
                return;
            }
            vec3 emLin = srgbToLinear(emissive);
            if (uShadingMode == 4) {
                // Soft low-glare Sculpt Clay lighting: camera-attached overhead key + cool wrap fill + subtle rim.
                // Uses continuous camera basis (uCameraRight / uCameraUp) so looking straight up/down has zero pole seam.
                vec3 vn = normalize(vec3(dot(n, uCameraRight), dot(n, uCameraUp), dot(n, viewDir)));
                float key = max(dot(vn, normalize(vec3(-0.28, 0.62, 0.73))), 0.0);
                float fill = max(dot(vn, normalize(vec3(0.58, -0.30, 0.76))), 0.0);
                float wrap = clamp(vn.z * 0.5 + 0.5, 0.0, 1.0);
                float spec = pow(max(dot(vn, normalize(vec3(-0.18, 0.44, 0.88))), 0.0), 14.0);
                float rim = pow(clamp(1.0 - max(vn.z, 0.0), 0.0, 1.0), 3.0);
                vec3 clayLight = vec3(0.16, 0.165, 0.18) + vec3(0.76, 0.75, 0.73) * key
                    + vec3(0.22, 0.24, 0.28) * fill + vec3(0.10) * wrap;
                vec3 hdrClay = baseLin * clayLight * (0.35 + 0.65 * ao) + vec3(0.075) * spec + baseLin * rim * 0.16 + emLin * 2.4;
                fragColor = vec4(clamp(linearToSrgb(pbrNeutralToneMap(hdrClay)), 0.0, 1.0), texAlpha);
                return;
            }
            if (uShadingMode == 5) {
                // Clean, simplistic Edit-mode solid shading: neutral headlight + soft hemisphere bounce, zero glare.
                float hemi = clamp(n.y * 0.5 + 0.5, 0.0, 1.0);
                float head = clamp(dot(n, viewDir), 0.0, 1.0);
                vec3 simpleLight = mix(vec3(0.28, 0.29, 0.32), vec3(0.54, 0.55, 0.58), hemi) + vec3(0.44) * head;
                vec3 hdrSimple = baseLin * simpleLight * (0.45 + 0.55 * ao) + emLin * 2.4;
                fragColor = vec4(clamp(linearToSrgb(pbrNeutralToneMap(hdrSimple)), 0.0, 1.0), texAlpha);
                return;
            }
            vec3 direct = evalOpenPbrLight(n, viewDir, KEY_LIGHT_DIR, vec3(2.45, 2.42, 2.38), baseLin, rough, metal, coatW, coatR, fuzzW, sssW)
                        + evalOpenPbrLight(n, viewDir, FILL_LIGHT_DIR, vec3(0.78, 0.82, 0.90), baseLin, rough, metal, coatW, coatR, fuzzW, sssW)
                        + evalOpenPbrLight(n, viewDir, RIM_LIGHT_DIR, vec3(0.52, 0.55, 0.62), baseLin, rough, metal, coatW, coatR, fuzzW, sssW);

            // OpenPBR split-sum studio IBL using Karis GGX envBRDF + roughness-weighted dominant reflection
            // direction so 100% rough dielectrics stay genuinely matte with zero fake grazing glare.
            float rClamped = clamp(rough, 0.045, 1.0);
            float kRIbl = 0.573333;
            vec3 baseDarkIbl = baseLin * (1.0 - kRIbl) / max(vec3(1.0) - kRIbl * baseLin, vec3(1e-3));
            vec3 baseIblAlbedo = mix(baseLin, baseDarkIbl, coatW * 0.85);
            vec3 f0 = mix(vec3(0.04), baseIblAlbedo, metal);
            vec2 envAb = envBRDFApprox(rClamped, ndotv);
            vec3 specBrdf = max(f0 * envAb.x + vec3(envAb.y), vec3(0.0));
            vec3 kd_ibl = max(vec3(1.0) - specBrdf, vec3(0.0)) * (1.0 - metal);
            vec3 irrad = evalStudioIrradiance(n);
            vec3 reflDir = reflect(-viewDir, n);
            float smoothness = clamp(1.0 - rClamped, 0.0, 1.0);
            vec3 specDir = normalize(mix(n, reflDir, smoothness * (sqrt(smoothness) + rClamped)));
            vec3 prefilt = evalStudioIbl(specDir, n, rClamped);
            float specOcc = clamp(pow(ndotv + ao, exp2(-16.0 * rClamped - 1.0)) - 1.0 + ao, 0.0, 1.0);
            vec3 ibl = kd_ibl * baseIblAlbedo * irrad * ao + specBrdf * prefilt * specOcc;
            if (coatW > 1e-4) {
                float cr = clamp(coatR, 0.045, 1.0);
                vec2 coatAb = envBRDFApprox(cr, ndotv);
                float coatEnvF = clamp(0.04 * coatAb.x + coatAb.y, 0.0, 1.0);
                float coatSmooth = clamp(1.0 - cr, 0.0, 1.0);
                vec3 coatDir = normalize(mix(n, reflDir, coatSmooth * (sqrt(coatSmooth) + cr)));
                vec3 coatPrefilt = evalStudioIbl(coatDir, n, cr);
                float coatOcc = clamp(pow(ndotv + ao, exp2(-16.0 * cr - 1.0)) - 1.0 + ao, 0.0, 1.0);
                ibl = ibl * (1.0 - coatW * coatEnvF) + vec3(coatW * coatEnvF) * coatPrefilt * coatOcc;
            }
            if (fuzzW > 1e-4) {
                vec3 fuzzCol = mix(vec3(1.0), baseLin * 0.65 + vec3(0.35), 0.35);
                float eFuzz = clamp(0.18 + 0.55 * pow(1.0 - ndotv, 2.2), 0.0, 0.85);
                ibl = ibl * (1.0 - fuzzW * eFuzz) + fuzzCol * (fuzzW * eFuzz) * irrad * ao;
            }

            vec3 hdr = direct * (0.25 + 0.75 * ao) + ibl + emLin * 2.4;
            vec3 lit = linearToSrgb(pbrNeutralToneMap(hdr));
            float xrayFresnel = pow(1.0 - ndotv, 2.2);
            float xrayAlpha = mix(0.28, 0.62, xrayFresnel);
            float alpha = uShadingMode == 3 ? xrayAlpha * texAlpha : texAlpha;
            fragColor = vec4(clamp(lit, 0.0, 1.0), alpha);
        }
    """
