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

        out vec3 vWorldPos;
        out vec3 vVertNormal;
        out vec3 vColor;
        out vec2 vUv;

        vec3 decodeOct(vec2 e) {
            vec3 n = vec3(e.x, e.y, 1.0 - abs(e.x) - abs(e.y));
            if (n.z < 0.0) {
                vec2 s = vec2(n.x >= 0.0 ? 1.0 : -1.0, n.y >= 0.0 ? 1.0 : -1.0);
                n.xy = (1.0 - abs(n.yx)) * s;
            }
            float len = length(n);
            return len > 1e-5 ? n / len : vec3(0.0);
        }

        void main() {
            vWorldPos = aPos;
            vVertNormal = decodeOct(aOctNormal);
            vColor = aColor.rgb;
            vUv = aUv0;
            vec4 clip = uViewProj * vec4(aPos, 1.0);
            clip.y = -clip.y;
            gl_Position = clip;
        }
    """

    const val MESH_FRAG: String = """
        #version 330 core
        in vec3 vWorldPos;
        in vec3 vVertNormal;
        in vec3 vColor;
        in vec2 vUv;

        uniform vec3 uCameraViewDir;
        uniform vec3 uCameraPos;
        uniform int uCameraOrtho;
        uniform int uShadingMode;
        uniform int uChannelSolo;
        uniform int uHasBaseColor;
        uniform int uHasAorm;
        uniform int uHasEmissive;
        uniform int uHasNormal;
        uniform sampler2D uBaseColorTex;
        uniform sampler2D uAormTex;
        uniform sampler2D uEmissiveTex;
        uniform sampler2D uNormalTex;

        out vec4 fragColor;

        vec3 perturbNormal(vec3 N, vec3 pos, vec2 uv, vec3 mapN) {
            vec3 dp1 = dFdx(pos);
            vec3 dp2 = dFdy(pos);
            vec2 duv1 = dFdx(uv);
            vec2 duv2 = dFdy(uv);
            vec3 dp2perp = cross(dp2, N);
            vec3 dp1perp = cross(N, dp1);
            vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
            vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
            float invmax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-8);
            mat3 TBN = mat3(T * invmax, B * invmax, N);
            return normalize(TBN * mapN);
        }

        void main() {
            // clip.y is flipped in MESH_VERT, so dFdy is negated relative to standard OpenGL screen space.
            vec3 faceN = cross(dFdy(vWorldPos), dFdx(vWorldPos));
            float faceLen = length(faceN);
            vec3 geomN = faceLen > 1e-8 ? faceN / faceLen : vec3(0.0, 1.0, 0.0);
            vec3 n = length(vVertNormal) > 0.2 ? normalize(vVertNormal) : geomN;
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
            if (base.r > 0.98 && base.g > 0.98 && base.b > 0.98) {
                base = vec3(0.71, 0.72, 0.74);
            }
            float ao = 1.0;
            float rough = 0.48;
            float metal = 0.0;
            vec3 emissive = vec3(0.0);

            if (uShadingMode == 1) {
                base = vec3(0.76, 0.58, 0.49);
            } else {
                vec2 uv = vec2(vUv.x, 1.0 - vUv.y);
                if (uHasBaseColor != 0) {
                    base = texture(uBaseColorTex, uv).rgb;
                }
                if (uHasAorm != 0) {
                    vec3 aorm = texture(uAormTex, uv).rgb;
                    ao = aorm.r;
                    rough = aorm.g;
                    metal = aorm.b;
                }
                if (uHasEmissive != 0) {
                    emissive = texture(uEmissiveTex, uv).rgb;
                }
                if (uHasNormal != 0) {
                    vec3 mapN = texture(uNormalTex, uv).rgb * 2.0 - 1.0;
                    if (dot(mapN.xy, mapN.xy) > 1e-4) {
                        n = perturbNormal(n, vWorldPos, uv, mapN);
                        ndotv = max(0.0, dot(n, viewDir));
                    }
                }
            }

            if (uChannelSolo == 1) { fragColor = vec4(base, 1.0); return; }
            if (uChannelSolo == 2) { fragColor = vec4(n * 0.5 + 0.5, 1.0); return; }
            if (uChannelSolo == 3) { fragColor = vec4(vec3(rough), 1.0); return; }
            if (uChannelSolo == 4) { fragColor = vec4(vec3(metal), 1.0); return; }
            if (uChannelSolo == 5) { fragColor = vec4(vec3(ao), 1.0); return; }
            if (uChannelSolo == 6) { fragColor = vec4(emissive, 1.0); return; }

            vec3 keyDir = normalize(vec3(0.577, 0.660, 0.480));
            vec3 fillDir = normalize(vec3(-0.680, 0.280, -0.678));
            float keyDot = max(0.0, dot(n, keyDir));
            float fillDot = max(0.0, dot(n, fillDir));
            float rimTerm = clamp(1.0 - ndotv, 0.0, 1.0);
            float rim = rimTerm * rimTerm * rimTerm;
            float hemi = 0.5 * (n.y + 1.0);
            vec3 halfVec = normalize(keyDir + viewDir);
            float shininess = 6.0 + (1.0 - rough) * 42.0;
            float specStrength = 0.28 * (1.0 - rough * 0.5) * (1.0 + metal * 0.5);
            float spec = pow(max(0.0, dot(n, halfVec)), shininess) * specStrength;
            float aoScale = 0.35 + 0.65 * ao;

            vec3 diffuseLight = vec3(0.23, 0.23, 0.24)
                + vec3(0.14, 0.14, 0.15) * hemi
                + vec3(0.76, 0.75, 0.74) * keyDot
                + vec3(0.24, 0.25, 0.27) * fillDot;
            vec3 specTint = mix(vec3(1.0), base, metal);
            vec3 lit = base * diffuseLight * aoScale
                + specTint * spec
                + vec3(0.16, 0.17, 0.19) * rim
                + emissive * 1.25;
            float alpha = uShadingMode == 3 ? 0.55 : 1.0;
            fragColor = vec4(clamp(lit, 0.0, 1.0), alpha);
        }
    """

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

    // Blender/moonshine-style crisp anti-aliased silhouette outline around selected objects (zero interior tint).
    const val OUTLINE_COMP_FRAG: String = """
        #version 330 core
        in vec2 vUv;
        uniform sampler2D uMaskTex;
        uniform vec2 uTexelSize;
        uniform vec3 uOutlineColor;
        out vec4 fragColor;

        float ringHit(float radius) {
            vec2 o = uTexelSize * radius;
            vec2 d = o * 0.70710678;
            float m = 0.0;
            m = max(m, texture(uMaskTex, vUv + vec2(o.x, 0.0)).r);
            m = max(m, texture(uMaskTex, vUv - vec2(o.x, 0.0)).r);
            m = max(m, texture(uMaskTex, vUv + vec2(0.0, o.y)).r);
            m = max(m, texture(uMaskTex, vUv - vec2(0.0, o.y)).r);
            m = max(m, texture(uMaskTex, vUv + d).r);
            m = max(m, texture(uMaskTex, vUv - d).r);
            m = max(m, texture(uMaskTex, vUv + vec2(d.x, -d.y)).r);
            m = max(m, texture(uMaskTex, vUv + vec2(-d.x, d.y)).r);
            return m;
        }

        void main() {
            if (texture(uMaskTex, vUv).r > 0.5) discard;
            float inner = ringHit(1.0);
            float outer = ringHit(2.0);
            float alpha = max(inner * 0.95, outer * 0.45);
            if (alpha < 0.01) discard;
            fragColor = vec4(uOutlineColor, alpha);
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
    const val POINT_VERT: String = """
        #version 330 core
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec3 aNormal;
        layout(location = 2) in vec4 aColor;
        layout(location = 3) in float aSize;
        uniform mat4 uViewProj;
        out vec3 vNormal;
        out vec4 vColor;
        void main() {
            vNormal = aNormal;
            vColor = aColor;
            vec4 clip = uViewProj * vec4(aPos, 1.0);
            clip.y = -clip.y;
            clip.z -= 0.00003 * clip.w;
            gl_Position = clip;
            gl_PointSize = aSize;
        }
    """

    const val POINT_FRAG: String = """
        #version 330 core
        in vec3 vNormal;
        in vec4 vColor;
        uniform vec3 uCameraViewDir;
        uniform int uCullBackfaces;
        out vec4 fragColor;
        void main() {
            vec2 d = gl_PointCoord - vec2(0.5);
            float r = length(d);
            if (r > 0.5) discard;
            float edge = smoothstep(0.5, 0.34, r);
            float border = smoothstep(0.30, 0.44, r);
            vec3 rgb = mix(vColor.rgb, vColor.rgb * 0.28, border * 0.65);
            fragColor = vec4(rgb, vColor.a * edge);
        }
    """
}
