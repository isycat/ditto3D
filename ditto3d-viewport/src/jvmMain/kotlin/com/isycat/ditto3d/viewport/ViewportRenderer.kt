package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.SurfaceRenderView
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import java.awt.image.BufferedImage
import java.io.File
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

data class RenderMeshInput(
    val id: Long,
    val surfaceView: SurfaceRenderView,
    val overlayView: EditOverlayView? = null,
    val overlayRenderView: ZeroCopyRenderView? = null,
    val triToFace: MemorySegment? = null,
    val triToFaceCount: Int = 0,
    val selected: Boolean = false,
    val materialTextures: List<PbrTextureSet> = emptyList(),
) {
    fun textureForSlot(slot: Int): PbrTextureSet = materialTextures.getOrNull(slot) ?: materialTextures.firstOrNull() ?: PbrTextureSet()
}

/** 3D surface brush cursor drawn directly in the hit tangent plane while hovering or sculpting. */
private data class FrameContext(
    val width: Int,
    val height: Int,
    val viewProj: FloatArray,
    val eye: Vec3,
    val cameraViewDir: Vec3,
    val shading: ShadingMode,
    val channelSolo: PbrChannelSolo,
    val showWireframeOverlay: Boolean,
)

internal data class ScreenPoint(val x: Float, val y: Float, val z: Float)

private data class TriIndices(val i0: Int, val i1: Int, val i2: Int)

private data class PbrSurfaceSample(
    val base: Vec3,
    val roughness: Float = 0.48f,
    val metallic: Float = 0f,
    val ao: Float = 1f,
    val emissive: Vec3 = Vec3.ZERO,
)

private data class TriLightInfo(
    val normal: Vec3,
    val viewDir: Vec3,
    val absNdotV: Float,
    val u0: Float,
    val v0: Float,
    val u1: Float,
    val v1: Float,
    val u2: Float,
    val v2: Float,
    val flatColor: Int,
    val selected: Boolean,
)

/**
 * Reusable zero-copy studio PBR viewport rasterizer reading directly from `dittomesh`'s
 * 48-byte off-heap `DmMoonshineVertex48` buffers, with perspective-correct UV0 PBR texture
 * sampling (`BaseColor`, `AORM`, `Emissive`, `Normal`), infinite anti-aliased ground plane,
 * and 3D tangent-plane sculpt brush cursor.
 */
class ViewportRenderer {
    private var width: Int = 0
    private var height: Int = 0
    private var colorBuffer: IntArray = IntArray(0)
    private var depthBuffer: FloatArray = FloatArray(0)
    private var projX: FloatArray = FloatArray(0)
    private var projY: FloatArray = FloatArray(0)
    private var projZ: FloatArray = FloatArray(0)
    private var projInvW: FloatArray = FloatArray(0)

    fun pixels(): IntArray = colorBuffer

    fun currentWidth(): Int = width

    fun currentHeight(): Int = height

    fun render(
        targetWidth: Int,
        targetHeight: Int,
        camera: OrbitCamera,
        meshes: List<RenderMeshInput>,
        shading: ShadingMode = ShadingMode.StudioPbr,
        showGrid: Boolean = true,
        showWireframeOverlay: Boolean = false,
        gizmoOrigin: Vec3? = null,
        channelSolo: PbrChannelSolo = PbrChannelSolo.Lit,
        sculptCursor: SculptCursorState? = null,
    ): IntArray {
        val w = max(targetWidth, 1)
        val h = max(targetHeight, 1)
        ensureBuffers(w, h)
        clearStudioBackground(w, h)

        val ctx = FrameContext(
            width = w,
            height = h,
            viewProj = camera.viewProjectionMatrix(w.toFloat() / h.toFloat()),
            eye = camera.eye,
            cameraViewDir = camera.facing(),
            shading = shading,
            channelSolo = channelSolo,
            showWireframeOverlay = showWireframeOverlay,
        )

        for (mesh in meshes) renderMesh(ctx, mesh)
        if (showGrid) {
            GroundGridRenderer.render(GridTarget(w, h, ctx.viewProj, colorBuffer, depthBuffer), camera)
        }
        if (gizmoOrigin != null) drawAxisGizmo(ctx, gizmoOrigin, camera.distance * GIZMO_SCALE_RATIO)
        if (sculptCursor != null) drawSculptCursor(ctx, sculptCursor)
        return colorBuffer
    }

    fun writePng(file: File) {
        require(width > 0 && height > 0) { "Render before writing PNG" }
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        img.setRGB(0, 0, width, height, colorBuffer, 0, width)
        file.parentFile?.mkdirs()
        ImageIO.write(img, "png", file)
    }

    private fun ensureBuffers(w: Int, h: Int) {
        val count = w * h
        if (width != w || height != h || colorBuffer.size != count) {
            width = w
            height = h
            colorBuffer = IntArray(count)
            depthBuffer = FloatArray(count)
        }
    }

    private fun ensureVertexScratch(vertexCount: Int) {
        if (projX.size < vertexCount) {
            projX = FloatArray(vertexCount)
            projY = FloatArray(vertexCount)
            projZ = FloatArray(vertexCount)
            projInvW = FloatArray(vertexCount)
        }
    }

    private fun clearStudioBackground(w: Int, h: Int) {
        depthBuffer.fill(Float.POSITIVE_INFINITY)
        val invH = 1f / max(h - 1, 1)
        for (y in 0 until h) {
            val t = y * invH
            val r = (BG_TOP_R + (BG_BOT_R - BG_TOP_R) * t).toInt()
            val g = (BG_TOP_G + (BG_BOT_G - BG_TOP_G) * t).toInt()
            val b = (BG_TOP_B + (BG_BOT_B - BG_TOP_B) * t).toInt()
            colorBuffer.fill(packArgb(r, g, b), y * w, (y + 1) * w)
        }
    }

    private fun drawAxisGizmo(ctx: FrameContext, origin: Vec3, length: Float) {
        drawLine3D(ctx, origin, origin + Vec3(length, 0f, 0f), AXIS_X_COLOR, depthTest = false)
        drawLine3D(ctx, origin, origin + Vec3(0f, length, 0f), AXIS_Y_COLOR, depthTest = false)
        drawLine3D(ctx, origin, origin + Vec3(0f, 0f, length), AXIS_Z_COLOR, depthTest = false)
    }

    private class TangentBasis(val center: Vec3, val u: Vec3, val v: Vec3)

    private fun drawSculptCursor(ctx: FrameContext, cursor: SculptCursorState) {
        val n = if (cursor.normal.length() > NORMAL_EPS) cursor.normal.normalized() else Vec3.UNIT_Y
        val ref = if (abs(n.y) < 0.9f) Vec3.UNIT_Y else Vec3.UNIT_X
        val tangentU = ref.cross(n).normalized()
        val tangentV = n.cross(tangentU).normalized()
        val lifted = cursor.center + n * (cursor.radius * CURSOR_LIFT_RATIO)
        val basis = TangentBasis(lifted, tangentU, tangentV)

        val outerColor = when {
            cursor.inverted -> CURSOR_INVERT_COLOR
            cursor.stroking -> CURSOR_ACTIVE_COLOR
            else -> CURSOR_IDLE_COLOR
        }
        drawCircle3D(ctx, basis, cursor.radius, outerColor)
        val inner = cursor.innerRatio.coerceIn(0f, 1f)
        if (inner in CURSOR_INNER_MIN_RATIO..CURSOR_INNER_MAX_RATIO) {
            drawCircle3D(ctx, basis, cursor.radius * inner, CURSOR_INNER_COLOR)
        }
        drawLine3D(ctx, lifted, lifted + n * (cursor.radius * CURSOR_NORMAL_RATIO), outerColor, depthTest = false)
    }

    private fun drawCircle3D(ctx: FrameContext, basis: TangentBasis, radius: Float, argb: Int) {
        var prev = basis.center + basis.u * radius
        for (i in 1..CURSOR_RING_SEGMENTS) {
            val angle = (i.toDouble() / CURSOR_RING_SEGMENTS * TWO_PI).toFloat()
            val next = basis.center + basis.u * (cos(angle) * radius) + basis.v * (sin(angle) * radius)
            drawLine3D(ctx, prev, next, argb, depthTest = false)
            prev = next
        }
    }

    private fun renderMesh(ctx: FrameContext, mesh: RenderMeshInput) {
        val view = mesh.surfaceView
        if (view.vertexCount <= 0 || view.triCount <= 0) return
        ensureVertexScratch(view.vertexCount)
        projectVertices(ctx, view.moonshineVertices, view.vertexCount)

        if (ctx.shading != ShadingMode.Wireframe) {
            rasterizeTriangles(ctx, mesh)
        }
        val drawWire = ctx.shading == ShadingMode.Wireframe || ctx.showWireframeOverlay
        val overlay = mesh.overlayView
        val topoView = mesh.overlayRenderView
        if (drawWire && overlay != null && topoView != null) {
            ensureVertexScratch(topoView.vertexCount)
            projectVertices(ctx, topoView.moonshineVertices, topoView.vertexCount)
            drawOverlayEdges(ctx, overlay, mesh.selected)
        }
    }

    private fun projectVertices(ctx: FrameContext, verts: MemorySegment, vertexCount: Int) {
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vp = ctx.viewProj
        val halfW = ctx.width * HALF
        val halfH = ctx.height * HALF

        for (i in 0 until vertexCount) {
            val base = i.toLong() * stride
            val x = verts.get(ValueLayout.JAVA_FLOAT, base)
            val y = verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Y)
            val z = verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Z)
            val cw = vp[M30] * x + vp[M31] * y + vp[M32] * z + vp[M33]
            if (cw > CLIP_W_EPS) {
                val invW = 1f / cw
                projInvW[i] = invW
                val cx = (vp[M00] * x + vp[M01] * y + vp[M02] * z + vp[M03]) * invW
                val cy = (vp[M10] * x + vp[M11] * y + vp[M12] * z + vp[M13]) * invW
                val cz = (vp[M20] * x + vp[M21] * y + vp[M22] * z + vp[M23]) * invW
                projX[i] = (cx + 1f) * halfW
                projY[i] = (1f - cy) * halfH
                projZ[i] = cz
            } else {
                projInvW[i] = 0f
            }
        }
    }

    private fun rasterizeTriangles(ctx: FrameContext, mesh: RenderMeshInput) {
        val view = mesh.surfaceView
        val tris = view.triIndices
        val slots = view.triMaterialSlots
        val verts = view.moonshineVertices
        for (t in 0 until view.triCount) {
            val tBase = t.toLong() * TRI_STRIDE_BYTES
            val tri = TriIndices(
                i0 = tris.get(ValueLayout.JAVA_INT, tBase),
                i1 = tris.get(ValueLayout.JAVA_INT, tBase + OFFSET_Y),
                i2 = tris.get(ValueLayout.JAVA_INT, tBase + OFFSET_Z),
            )
            if (isTriangleVisible(tri, view.vertexCount)) {
                val slot = slots.get(ValueLayout.JAVA_INT, t.toLong() * OFFSET_Y)
                fillTriangle(ctx, verts, tri, mesh.textureForSlot(slot), mesh.selected)
            }
        }
    }

    private fun isTriangleVisible(tri: TriIndices, vertexCount: Int): Boolean {
        val inBounds = tri.i0 in 0 until vertexCount &&
            tri.i1 in 0 until vertexCount &&
            tri.i2 in 0 until vertexCount
        return inBounds && projInvW[tri.i0] > 0f && projInvW[tri.i1] > 0f && projInvW[tri.i2] > 0f
    }

    private fun fillTriangle(ctx: FrameContext, verts: MemorySegment, tri: TriIndices, textures: PbrTextureSet, selected: Boolean) {
        val x0 = projX[tri.i0]
        val y0 = projY[tri.i0]
        val x1 = projX[tri.i1]
        val y1 = projY[tri.i1]
        val x2 = projX[tri.i2]
        val y2 = projY[tri.i2]
        val area = edgeCross(x2 - x0, y1 - y0, y2 - y0, x1 - x0)
        if (abs(area) < AREA_EPS) return

        val minX = max(0, floor(min(x0, min(x1, x2))).toInt())
        val maxX = min(ctx.width - 1, ceil(max(x0, max(x1, x2))).toInt())
        val minY = max(0, floor(min(y0, min(y1, y2))).toInt())
        val maxY = min(ctx.height - 1, ceil(max(y0, max(y1, y2))).toInt())
        if (minX > maxX || minY > maxY) return

        val invArea = 1f / area
        val lightInfo = buildTriangleLightInfo(verts, tri, ctx, selected)
        val textured = textures.hasAny
        val isXRay = ctx.shading == ShadingMode.XRay
        val z0 = projZ[tri.i0]
        val z1 = projZ[tri.i1]
        val z2 = projZ[tri.i2]
        val iw0 = projInvW[tri.i0]
        val iw1 = projInvW[tri.i1]
        val iw2 = projInvW[tri.i2]

        for (py in minY..maxY) {
            val sy = py + HALF
            val rowOffset = py * ctx.width
            for (px in minX..maxX) {
                val sx = px + HALF
                val w0 = edgeCross(sx - x1, y2 - y1, sy - y1, x2 - x1) * invArea
                val w1 = edgeCross(sx - x2, y0 - y2, sy - y2, x0 - x2) * invArea
                val w2 = 1f - w0 - w1
                if (w0 < 0f || w1 < 0f || w2 < 0f) continue

                val idx = rowOffset + px
                val depth = w0 * z0 + w1 * z1 + w2 * z2
                if (depth >= depthBuffer[idx]) continue

                val pixelColor = if (textured) {
                    val invDenom = 1f / max(w0 * iw0 + w1 * iw1 + w2 * iw2, CLIP_W_EPS)
                    val u = (w0 * lightInfo.u0 * iw0 + w1 * lightInfo.u1 * iw1 + w2 * lightInfo.u2 * iw2) * invDenom
                    val v = (w0 * lightInfo.v0 * iw0 + w1 * lightInfo.v1 * iw1 + w2 * lightInfo.v2 * iw2) * invDenom
                    shadeTexturedPixel(ctx.channelSolo, textures, lightInfo, u, v)
                } else {
                    lightInfo.flatColor
                }
                writePixel(idx, depth, pixelColor, isXRay)
            }
        }
    }

    private fun writePixel(idx: Int, depth: Float, color: Int, isXRay: Boolean) {
        if (isXRay) {
            colorBuffer[idx] = blendArgb(colorBuffer[idx], color, XRAY_ALPHA)
        } else {
            depthBuffer[idx] = depth
            colorBuffer[idx] = color
        }
    }

    private fun buildTriangleLightInfo(verts: MemorySegment, tri: TriIndices, ctx: FrameContext, selected: Boolean): TriLightInfo {
        val p0 = readPos(verts, tri.i0)
        val p1 = readPos(verts, tri.i1)
        val p2 = readPos(verts, tri.i2)
        val rawN = (p1 - p0).cross(p2 - p0)
        val unitN = if (rawN.length() > NORMAL_EPS) rawN.normalized() else Vec3.UNIT_Y

        // Use uniform camera view direction so coplanar triangles on flat faces shade seamlessly with zero diagonal split.
        val viewDir = ctx.cameraViewDir
        val ndotv = unitN.dot(viewDir)
        val normal = if (ndotv < 0f) unitN * -1f else unitN

        val base = resolveBaseColor(verts, tri.i0, selected)
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val b0 = tri.i0.toLong() * stride
        val b1 = tri.i1.toLong() * stride
        val b2 = tri.i2.toLong() * stride
        val info = TriLightInfo(
            normal = normal,
            viewDir = viewDir,
            absNdotV = abs(ndotv),
            u0 = verts.get(ValueLayout.JAVA_FLOAT, b0 + OFFSET_UV0_U),
            v0 = verts.get(ValueLayout.JAVA_FLOAT, b0 + OFFSET_UV0_V),
            u1 = verts.get(ValueLayout.JAVA_FLOAT, b1 + OFFSET_UV0_U),
            v1 = verts.get(ValueLayout.JAVA_FLOAT, b1 + OFFSET_UV0_V),
            u2 = verts.get(ValueLayout.JAVA_FLOAT, b2 + OFFSET_UV0_U),
            v2 = verts.get(ValueLayout.JAVA_FLOAT, b2 + OFFSET_UV0_V),
            flatColor = 0,
            selected = selected,
        )
        return info.copy(flatColor = computeStudioLight(info, PbrSurfaceSample(base = base)))
    }

    private fun shadeTexturedPixel(solo: PbrChannelSolo, textures: PbrTextureSet, info: TriLightInfo, u: Float, v: Float): Int {
        val bcArgb = textures.baseColor?.sampleArgb(u, v) ?: DEFAULT_ALBEDO_ARGB
        var baseR = ((bcArgb ushr SHIFT_RED) and BYTE_MASK) / CHANNEL_MAX
        var baseG = ((bcArgb ushr SHIFT_GREEN) and BYTE_MASK) / CHANNEL_MAX
        var baseB = (bcArgb and BYTE_MASK) / CHANNEL_MAX
        if (info.selected) {
            baseR = (baseR * SEL_KEEP_R + SEL_TINT_R).coerceAtMost(1f)
            baseG = (baseG * SEL_KEEP_G + SEL_TINT_G).coerceAtMost(1f)
            baseB = (baseB * SEL_KEEP_B + SEL_TINT_B).coerceAtMost(1f)
        }

        val aormArgb = textures.aorm?.sampleArgb(u, v)
        val ao = if (aormArgb != null) ((aormArgb ushr SHIFT_RED) and BYTE_MASK) / CHANNEL_MAX else 1f
        val roughness = if (aormArgb != null) ((aormArgb ushr SHIFT_GREEN) and BYTE_MASK) / CHANNEL_MAX else DEFAULT_ROUGHNESS
        val metallic = if (aormArgb != null) (aormArgb and BYTE_MASK) / CHANNEL_MAX else 0f
        val heightVal = if (aormArgb != null) ((aormArgb ushr SHIFT_ALPHA) and BYTE_MASK) / CHANNEL_MAX else HALF
        val opacity = ((bcArgb ushr SHIFT_ALPHA) and BYTE_MASK) / CHANNEL_MAX

        val emArgb = textures.emissive?.sampleArgb(u, v)
        val emissive = if (emArgb != null) {
            Vec3(
                ((emArgb ushr SHIFT_RED) and BYTE_MASK) / CHANNEL_MAX,
                ((emArgb ushr SHIFT_GREEN) and BYTE_MASK) / CHANNEL_MAX,
                (emArgb and BYTE_MASK) / CHANNEL_MAX,
            )
        } else {
            Vec3.ZERO
        }

        return when (solo) {
            PbrChannelSolo.BaseColor -> packFloatRgb(baseR, baseG, baseB)
            PbrChannelSolo.AmbientOcclusion -> packFloatRgb(ao, ao, ao)
            PbrChannelSolo.Roughness -> packFloatRgb(roughness, roughness, roughness)
            PbrChannelSolo.Metallic -> packFloatRgb(metallic, metallic, metallic)
            PbrChannelSolo.Emissive -> packFloatRgb(emissive.x, emissive.y, emissive.z)
            PbrChannelSolo.Normal -> packFloatRgb(info.normal.x * HALF + HALF, info.normal.y * HALF + HALF, info.normal.z * HALF + HALF)
            PbrChannelSolo.Height -> packFloatRgb(heightVal, heightVal, heightVal)
            PbrChannelSolo.Opacity -> packFloatRgb(opacity, opacity, opacity)
            PbrChannelSolo.Lit -> computeStudioLight(
                info = info,
                sample = PbrSurfaceSample(Vec3(baseR, baseG, baseB), roughness, metallic, ao, emissive),
            )
        }
    }

    private fun readPos(verts: MemorySegment, index: Int): Vec3 {
        val base = index.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
        return Vec3(
            verts.get(ValueLayout.JAVA_FLOAT, base),
            verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Y),
            verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Z),
        )
    }

    private fun resolveBaseColor(verts: MemorySegment, index: Int, selected: Boolean): Vec3 {
        val packed = verts.get(ValueLayout.JAVA_INT, index.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES + OFFSET_COLOR)
        var r = ((packed and BYTE_MASK) / CHANNEL_MAX).coerceIn(MIN_ALBEDO, 1f)
        var g = (((packed ushr SHIFT_GREEN) and BYTE_MASK) / CHANNEL_MAX).coerceIn(MIN_ALBEDO, 1f)
        var b = (((packed ushr SHIFT_RED) and BYTE_MASK) / CHANNEL_MAX).coerceIn(MIN_ALBEDO, 1f)
        if (r > WHITE_EPS && g > WHITE_EPS && b > WHITE_EPS) {
            r = STUDIO_GRAY_R
            g = STUDIO_GRAY_G
            b = STUDIO_GRAY_B
        }
        if (selected) {
            r = (r * SEL_KEEP_R + SEL_TINT_R).coerceAtMost(1f)
            g = (g * SEL_KEEP_G + SEL_TINT_G).coerceAtMost(1f)
            b = (b * SEL_KEEP_B + SEL_TINT_B).coerceAtMost(1f)
        }
        return Vec3(r, g, b)
    }

    private fun computeStudioLight(info: TriLightInfo, sample: PbrSurfaceSample): Int {
        val base = sample.base
        val normal = info.normal
        val keyDot = max(0f, normal.dot(KEY_LIGHT_DIR))
        val fillDot = max(0f, normal.dot(FILL_LIGHT_DIR))
        val rimTerm = (1f - info.absNdotV).coerceIn(0f, 1f)
        val rim = rimTerm * rimTerm * rimTerm
        val hemi = HALF * (normal.y + 1f)
        val halfVec = (KEY_LIGHT_DIR + info.viewDir).normalized()
        val rough = sample.roughness.coerceIn(0f, 1f)
        val metal = sample.metallic.coerceIn(0f, 1f)
        val shininess = MIN_SPEC_POWER + (1f - rough) * SPEC_POWER_RANGE
        val specStrength = SPEC_STRENGTH * (1f - rough * HALF) * (1f + metal * HALF)
        val spec = max(0f, normal.dot(halfVec)).pow(shininess) * specStrength
        val aoScale = MIN_AO + (1f - MIN_AO) * sample.ao

        val specR = spec * (1f - metal + metal * base.x)
        val specG = spec * (1f - metal + metal * base.y)
        val specB = spec * (1f - metal + metal * base.z)
        val em = sample.emissive
        val litR = (
            base.x * (AMBIENT_R + HEMI_R * hemi + KEY_R * keyDot + FILL_R * fillDot) * aoScale + specR + rim * RIM_R +
                em.x * EMISSIVE_BOOST
            ).coerceIn(0f, 1f)
        val litG = (
            base.y * (AMBIENT_G + HEMI_G * hemi + KEY_G * keyDot + FILL_G * fillDot) * aoScale + specG + rim * RIM_G +
                em.y * EMISSIVE_BOOST
            ).coerceIn(0f, 1f)
        val litB = (
            base.z * (AMBIENT_B + HEMI_B * hemi + KEY_B * keyDot + FILL_B * fillDot) * aoScale + specB + rim * RIM_B +
                em.z * EMISSIVE_BOOST
            ).coerceIn(0f, 1f)
        return packFloatRgb(litR, litG, litB)
    }

    private fun drawOverlayEdges(ctx: FrameContext, overlay: EditOverlayView, meshSelected: Boolean) {
        val pairs = overlay.edges.edgePairs
        val flags = overlay.edges.edgeFlags
        for (e in 0 until overlay.edges.edgeCount) {
            val base = e.toLong() * EDGE_PAIR_BYTES
            val a = pairs.get(ValueLayout.JAVA_INT, base)
            val b = pairs.get(ValueLayout.JAVA_INT, base + OFFSET_Y)
            if (!isEdgeVisible(a, b)) continue
            val flag = flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt()
            val color = when {
                (flag and EditOverlayView.EDGE_SELECTED_BIT) != 0 -> EDGE_SELECTED_COLOR
                (flag and EditOverlayView.EDGE_SEAM_BIT) != 0 -> EDGE_SEAM_COLOR
                (flag and EditOverlayView.EDGE_SHARP_BIT) != 0 -> EDGE_SHARP_COLOR
                meshSelected -> WIRE_SELECTED_COLOR
                else -> WIRE_DEFAULT_COLOR
            }
            val pA = ScreenPoint(projX[a], projY[a], projZ[a] - WIRE_DEPTH_BIAS)
            val pB = ScreenPoint(projX[b], projY[b], projZ[b] - WIRE_DEPTH_BIAS)
            drawScreenLine(ctx, pA, pB, color, depthTest = true)
        }
    }

    private fun isEdgeVisible(a: Int, b: Int): Boolean = a in projX.indices && b in projX.indices && projInvW[a] > 0f && projInvW[b] > 0f

    private fun drawLine3D(ctx: FrameContext, a: Vec3, b: Vec3, argb: Int, depthTest: Boolean) {
        val vp = ctx.viewProj
        var ax = vp[M00] * a.x + vp[M01] * a.y + vp[M02] * a.z + vp[M03]
        var ay = vp[M10] * a.x + vp[M11] * a.y + vp[M12] * a.z + vp[M13]
        var az = vp[M20] * a.x + vp[M21] * a.y + vp[M22] * a.z + vp[M23]
        var aw = vp[M30] * a.x + vp[M31] * a.y + vp[M32] * a.z + vp[M33]

        var bx = vp[M00] * b.x + vp[M01] * b.y + vp[M02] * b.z + vp[M03]
        var by = vp[M10] * b.x + vp[M11] * b.y + vp[M12] * b.z + vp[M13]
        var bz = vp[M20] * b.x + vp[M21] * b.y + vp[M22] * b.z + vp[M23]
        var bw = vp[M30] * b.x + vp[M31] * b.y + vp[M32] * b.z + vp[M33]

        if (aw <= CLIP_W_EPS && bw <= CLIP_W_EPS) return
        if (aw <= CLIP_W_EPS) {
            val t = (CLIP_W_EPS - aw) / (bw - aw)
            ax += (bx - ax) * t
            ay += (by - ay) * t
            az += (bz - az) * t
            aw = CLIP_W_EPS
        } else if (bw <= CLIP_W_EPS) {
            val t = (CLIP_W_EPS - bw) / (aw - bw)
            bx += (ax - bx) * t
            by += (ay - by) * t
            bz += (az - bz) * t
            bw = CLIP_W_EPS
        }

        val invA = 1f / aw
        val invB = 1f / bw
        val halfW = ctx.width * HALF
        val halfH = ctx.height * HALF
        val pA = ScreenPoint((ax * invA + 1f) * halfW, (1f - ay * invA) * halfH, az * invA)
        val pB = ScreenPoint((bx * invB + 1f) * halfW, (1f - by * invB) * halfH, bz * invB)
        drawScreenLine(ctx, pA, pB, argb, depthTest)
    }

    private fun drawScreenLine(ctx: FrameContext, a: ScreenPoint, b: ScreenPoint, argb: Int, depthTest: Boolean) {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val steps = max(abs(dx), abs(dy)).toInt().coerceIn(1, max(ctx.width, ctx.height) * 2)
        val invSteps = 1f / steps
        for (s in 0..steps) {
            val t = s * invSteps
            val px = (a.x + dx * t).toInt()
            val py = (a.y + dy * t).toInt()
            if (px !in 0 until ctx.width || py !in 0 until ctx.height) continue
            val idx = py * ctx.width + px
            val z = a.z + (b.z - a.z) * t
            if (!depthTest || z <= depthBuffer[idx]) {
                colorBuffer[idx] = argb
            }
        }
    }

    private fun edgeCross(acx: Float, aby: Float, acy: Float, abx: Float): Float = acx * aby - acy * abx

    private fun blendArgb(dst: Int, src: Int, alpha: Float): Int {
        val inv = 1f - alpha
        val dr = (dst ushr SHIFT_RED) and BYTE_MASK
        val dg = (dst ushr SHIFT_GREEN) and BYTE_MASK
        val db = dst and BYTE_MASK
        val sr = (src ushr SHIFT_RED) and BYTE_MASK
        val sg = (src ushr SHIFT_GREEN) and BYTE_MASK
        val sb = src and BYTE_MASK
        val r = (dr * inv + sr * alpha).toInt().coerceIn(0, BYTE_MASK)
        val g = (dg * inv + sg * alpha).toInt().coerceIn(0, BYTE_MASK)
        val b = (db * inv + sb * alpha).toInt().coerceIn(0, BYTE_MASK)
        return packArgb(r, g, b)
    }

    private fun packFloatRgb(r: Float, g: Float, b: Float): Int =
        packArgb((r * CHANNEL_MAX).toInt(), (g * CHANNEL_MAX).toInt(), (b * CHANNEL_MAX).toInt())

    private fun packArgb(r: Int, g: Int, b: Int): Int = (BYTE_MASK shl SHIFT_ALPHA) or (r shl SHIFT_RED) or (g shl SHIFT_GREEN) or b

    private companion object {
        const val HALF = 0.5f
        const val TWO_PI = 2.0 * PI
        const val CLIP_W_EPS = 1e-4f
        const val AREA_EPS = 1e-4f
        const val NORMAL_EPS = 1e-8f
        const val WIRE_DEPTH_BIAS = 0.0005f
        const val XRAY_ALPHA = 0.55f
        const val GIZMO_SCALE_RATIO = 0.16f
        const val CURSOR_RING_SEGMENTS = 36
        const val CURSOR_LIFT_RATIO = 0.02f
        const val CURSOR_INNER_MIN_RATIO = 0.02f
        const val CURSOR_INNER_MAX_RATIO = 0.98f
        const val CURSOR_NORMAL_RATIO = 0.35f

        const val OFFSET_Y = 4L
        const val OFFSET_Z = 8L
        const val OFFSET_COLOR = 20L
        const val OFFSET_UV0_U = 24L
        const val OFFSET_UV0_V = 28L
        const val TRI_STRIDE_BYTES = 12L
        const val EDGE_PAIR_BYTES = 8L

        const val M00 = 0
        const val M10 = 1
        const val M20 = 2
        const val M30 = 3
        const val M01 = 4
        const val M11 = 5
        const val M21 = 6
        const val M31 = 7
        const val M02 = 8
        const val M12 = 9
        const val M22 = 10
        const val M32 = 11
        const val M03 = 12
        const val M13 = 13
        const val M23 = 14
        const val M33 = 15

        const val BYTE_MASK = 0xFF
        const val SHIFT_ALPHA = 24
        const val SHIFT_RED = 16
        const val SHIFT_GREEN = 8
        const val CHANNEL_MAX = 255f
        const val MIN_ALBEDO = 0.08f
        const val WHITE_EPS = 0.98f
        const val DEFAULT_ALBEDO_ARGB = 0xFFBCC2CC.toInt()

        const val BG_TOP_R = 23f
        const val BG_TOP_G = 24f
        const val BG_TOP_B = 29f
        const val BG_BOT_R = 20f
        const val BG_BOT_G = 21f
        const val BG_BOT_B = 26f

        const val STUDIO_GRAY_R = 0.71f
        const val STUDIO_GRAY_G = 0.72f
        const val STUDIO_GRAY_B = 0.74f
        const val SEL_KEEP_R = 0.90f
        const val SEL_TINT_R = 0.054f
        const val SEL_KEEP_G = 0.90f
        const val SEL_TINT_G = 0.071f
        const val SEL_KEEP_B = 0.90f
        const val SEL_TINT_B = 0.100f

        val KEY_LIGHT_DIR = Vec3(0.577f, 0.660f, 0.480f).normalized()
        val FILL_LIGHT_DIR = Vec3(-0.680f, 0.280f, -0.678f).normalized()
        const val DEFAULT_ROUGHNESS = 0.48f
        const val MIN_SPEC_POWER = 6f
        const val SPEC_POWER_RANGE = 42f
        const val SPEC_STRENGTH = 0.28f
        const val MIN_AO = 0.35f
        const val EMISSIVE_BOOST = 1.25f
        const val AMBIENT_R = 0.23f
        const val AMBIENT_G = 0.23f
        const val AMBIENT_B = 0.24f
        const val HEMI_R = 0.14f
        const val HEMI_G = 0.14f
        const val HEMI_B = 0.15f
        const val KEY_R = 0.76f
        const val KEY_G = 0.75f
        const val KEY_B = 0.74f
        const val FILL_R = 0.24f
        const val FILL_G = 0.25f
        const val FILL_B = 0.27f
        const val RIM_R = 0.16f
        const val RIM_G = 0.17f
        const val RIM_B = 0.19f

        const val AXIS_X_COLOR = 0xFFEF5B5B.toInt()
        const val AXIS_Y_COLOR = 0xFF6CCB5F.toInt()
        const val AXIS_Z_COLOR = 0xFF4F8BFF.toInt()
        const val EDGE_SELECTED_COLOR = 0xFF8AB4FF.toInt()
        const val EDGE_SEAM_COLOR = 0xFFEF5B5B.toInt()
        const val EDGE_SHARP_COLOR = 0xFF4F8BFF.toInt()
        const val WIRE_SELECTED_COLOR = 0xFF8AB4FF.toInt()
        const val WIRE_DEFAULT_COLOR = 0xFF3A3D48.toInt()

        const val CURSOR_IDLE_COLOR = 0xFF8AB4FF.toInt()
        const val CURSOR_INNER_COLOR = 0xFF5B8DEF.toInt()
        const val CURSOR_ACTIVE_COLOR = 0xFFF2B53D.toInt()
        const val CURSOR_INVERT_COLOR = 0xFFEF5B5B.toInt()
    }
}
