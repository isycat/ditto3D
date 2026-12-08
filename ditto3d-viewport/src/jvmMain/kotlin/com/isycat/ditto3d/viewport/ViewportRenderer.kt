package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import java.awt.image.BufferedImage
import java.io.File
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

data class RenderMeshInput(
    val id: Long,
    val renderView: ZeroCopyRenderView,
    val overlayView: EditOverlayView? = null,
    val selected: Boolean = false,
)

private data class FrameContext(
    val width: Int,
    val height: Int,
    val viewProj: FloatArray,
    val eye: Vec3,
    val shading: ShadingMode,
    val showWireframeOverlay: Boolean,
)

private data class ScreenPoint(val x: Float, val y: Float, val z: Float)

private data class TriIndices(val i0: Int, val i1: Int, val i2: Int)

/**
 * Reusable zero-copy studio viewport rasterizer reading directly from `dittomesh`'s
 * 48-byte off-heap `DmMoonshineVertex48` buffers.
 */
class ViewportRenderer {
    private var width: Int = 0
    private var height: Int = 0
    private var colorBuffer: IntArray = IntArray(0)
    private var depthBuffer: FloatArray = FloatArray(0)
    private var projX: FloatArray = FloatArray(0)
    private var projY: FloatArray = FloatArray(0)
    private var projZ: FloatArray = FloatArray(0)
    private var projW: FloatArray = FloatArray(0)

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
            shading = shading,
            showWireframeOverlay = showWireframeOverlay,
        )

        if (showGrid) drawGroundGrid(ctx, camera.distance)
        for (mesh in meshes) renderMesh(ctx, mesh)
        if (gizmoOrigin != null) drawAxisGizmo(ctx, gizmoOrigin, camera.distance * GIZMO_SCALE_RATIO)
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
            projW = FloatArray(vertexCount)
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

    private fun drawGroundGrid(ctx: FrameContext, cameraDistance: Float) {
        val logStep = floor(log10(max(cameraDistance.toDouble() * GRID_DISTANCE_SCALE, MIN_GRID_STEP)))
        val step = TEN.pow(logStep).toFloat()
        val extent = step * GRID_HALF_LINES
        for (i in -GRID_HALF_LINES..GRID_HALF_LINES) {
            val coord = i * step
            val isAxis = i == 0
            val major = i % GRID_MAJOR_STRIDE == 0
            val colZ = when {
                isAxis -> AXIS_Z_COLOR
                major -> GRID_MAJOR_COLOR
                else -> GRID_MINOR_COLOR
            }
            val colX = when {
                isAxis -> AXIS_X_COLOR
                major -> GRID_MAJOR_COLOR
                else -> GRID_MINOR_COLOR
            }
            drawLine3D(ctx, Vec3(coord, 0f, -extent), Vec3(coord, 0f, extent), colZ, depthTest = true)
            drawLine3D(ctx, Vec3(-extent, 0f, coord), Vec3(extent, 0f, coord), colX, depthTest = true)
        }
    }

    private fun drawAxisGizmo(ctx: FrameContext, origin: Vec3, length: Float) {
        drawLine3D(ctx, origin, origin + Vec3(length, 0f, 0f), AXIS_X_COLOR, depthTest = false)
        drawLine3D(ctx, origin, origin + Vec3(0f, length, 0f), AXIS_Y_COLOR, depthTest = false)
        drawLine3D(ctx, origin, origin + Vec3(0f, 0f, length), AXIS_Z_COLOR, depthTest = false)
    }

    private fun renderMesh(ctx: FrameContext, mesh: RenderMeshInput) {
        val view = mesh.renderView
        if (view.vertexCount <= 0 || view.triCount <= 0) return
        ensureVertexScratch(view.vertexCount)
        projectVertices(ctx, view)

        if (ctx.shading != ShadingMode.Wireframe) {
            rasterizeTriangles(ctx, view, mesh.selected)
        }
        val overlay = mesh.overlayView
        if ((ctx.shading == ShadingMode.Wireframe || ctx.showWireframeOverlay) && overlay != null) {
            drawOverlayEdges(ctx, overlay, mesh.selected)
        }
    }

    private fun projectVertices(ctx: FrameContext, view: ZeroCopyRenderView) {
        val verts = view.moonshineVertices
        val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
        val vp = ctx.viewProj
        val halfW = ctx.width * HALF
        val halfH = ctx.height * HALF

        for (i in 0 until view.vertexCount) {
            val base = i.toLong() * stride
            val x = verts.get(ValueLayout.JAVA_FLOAT, base)
            val y = verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Y)
            val z = verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Z)
            val cw = vp[M30] * x + vp[M31] * y + vp[M32] * z + vp[M33]
            projW[i] = cw
            if (cw > CLIP_W_EPS) {
                val invW = 1f / cw
                val cx = (vp[M00] * x + vp[M01] * y + vp[M02] * z + vp[M03]) * invW
                val cy = (vp[M10] * x + vp[M11] * y + vp[M12] * z + vp[M13]) * invW
                val cz = (vp[M20] * x + vp[M21] * y + vp[M22] * z + vp[M23]) * invW
                projX[i] = (cx + 1f) * halfW
                projY[i] = (1f - cy) * halfH
                projZ[i] = cz
            }
        }
    }

    private fun rasterizeTriangles(ctx: FrameContext, view: ZeroCopyRenderView, selected: Boolean) {
        val tris = view.triIndices
        val verts = view.moonshineVertices
        for (t in 0 until view.triCount) {
            val tBase = t.toLong() * TRI_STRIDE_BYTES
            val tri = TriIndices(
                i0 = tris.get(ValueLayout.JAVA_INT, tBase),
                i1 = tris.get(ValueLayout.JAVA_INT, tBase + OFFSET_Y),
                i2 = tris.get(ValueLayout.JAVA_INT, tBase + OFFSET_Z),
            )
            if (isTriangleVisible(tri, view.vertexCount)) {
                fillTriangle(ctx, verts, tri, selected)
            }
        }
    }

    private fun isTriangleVisible(tri: TriIndices, vertexCount: Int): Boolean {
        val inBounds = tri.i0 in 0 until vertexCount &&
            tri.i1 in 0 until vertexCount &&
            tri.i2 in 0 until vertexCount
        return inBounds && projW[tri.i0] > CLIP_W_EPS && projW[tri.i1] > CLIP_W_EPS && projW[tri.i2] > CLIP_W_EPS
    }

    private fun fillTriangle(ctx: FrameContext, verts: MemorySegment, tri: TriIndices, selected: Boolean) {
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
        val color = shadeTriangle(verts, tri, ctx.eye, selected, ctx.shading)
        val z0 = projZ[tri.i0]
        val z1 = projZ[tri.i1]
        val z2 = projZ[tri.i2]
        val isXRay = ctx.shading == ShadingMode.XRay

        for (py in minY..maxY) {
            val sy = py + HALF
            val rowOffset = py * ctx.width
            for (px in minX..maxX) {
                val sx = px + HALF
                val w0 = edgeCross(sx - x1, y2 - y1, sy - y1, x2 - x1) * invArea
                val w1 = edgeCross(sx - x2, y0 - y2, sy - y2, x0 - x2) * invArea
                val w2 = 1f - w0 - w1
                if (w0 >= 0f && w1 >= 0f && w2 >= 0f) {
                    writePixel(rowOffset + px, w0 * z0 + w1 * z1 + w2 * z2, color, isXRay)
                }
            }
        }
    }

    private fun writePixel(idx: Int, depth: Float, color: Int, isXRay: Boolean) {
        if (depth >= depthBuffer[idx]) return
        if (isXRay) {
            colorBuffer[idx] = blendArgb(colorBuffer[idx], color, XRAY_ALPHA)
        } else {
            depthBuffer[idx] = depth
            colorBuffer[idx] = color
        }
    }

    private fun shadeTriangle(verts: MemorySegment, tri: TriIndices, eye: Vec3, selected: Boolean, shading: ShadingMode): Int {
        val p0 = readPos(verts, tri.i0)
        val p1 = readPos(verts, tri.i1)
        val p2 = readPos(verts, tri.i2)
        val rawN = (p1 - p0).cross(p2 - p0)
        val unitN = if (rawN.length() > NORMAL_EPS) rawN.normalized() else Vec3.UNIT_Y

        val center = (p0 + p1 + p2) * THIRD
        val viewDir = (eye - center).normalized()
        val ndotv = unitN.dot(viewDir)
        val normal = if (ndotv < 0f) unitN * -1f else unitN

        val base = resolveBaseColor(verts, tri.i0, selected, shading)
        return computeStudioLight(base, normal, viewDir, abs(ndotv))
    }

    private fun readPos(verts: MemorySegment, index: Int): Vec3 {
        val base = index.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES
        return Vec3(
            verts.get(ValueLayout.JAVA_FLOAT, base),
            verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Y),
            verts.get(ValueLayout.JAVA_FLOAT, base + OFFSET_Z),
        )
    }

    private fun resolveBaseColor(verts: MemorySegment, index: Int, selected: Boolean, shading: ShadingMode): Vec3 {
        val packed = verts.get(ValueLayout.JAVA_INT, index.toLong() * DittoMeshNative.MOONSHINE_VERTEX_BYTES + OFFSET_COLOR)
        var r = ((packed and BYTE_MASK) / CHANNEL_MAX).coerceIn(MIN_ALBEDO, 1f)
        var g = (((packed ushr SHIFT_GREEN) and BYTE_MASK) / CHANNEL_MAX).coerceIn(MIN_ALBEDO, 1f)
        var b = (((packed ushr SHIFT_BLUE) and BYTE_MASK) / CHANNEL_MAX).coerceIn(MIN_ALBEDO, 1f)
        if (r > WHITE_EPS && g > WHITE_EPS && b > WHITE_EPS) {
            r = STUDIO_GRAY_R
            g = STUDIO_GRAY_G
            b = STUDIO_GRAY_B
        }
        if (shading == ShadingMode.MatCap) {
            r = MATCAP_R
            g = MATCAP_G
            b = MATCAP_B
        }
        if (selected) {
            r = (r * SEL_KEEP_R + SEL_TINT_R).coerceAtMost(1f)
            g = (g * SEL_KEEP_G + SEL_TINT_G).coerceAtMost(1f)
            b = (b * SEL_KEEP_B + SEL_TINT_B).coerceAtMost(1f)
        }
        return Vec3(r, g, b)
    }

    private fun computeStudioLight(base: Vec3, normal: Vec3, viewDir: Vec3, absNdotV: Float): Int {
        val keyDot = max(0f, normal.dot(KEY_LIGHT_DIR))
        val fillDot = max(0f, normal.dot(FILL_LIGHT_DIR))
        val rimTerm = (1f - absNdotV).coerceIn(0f, 1f)
        val rim = rimTerm * rimTerm * rimTerm
        val hemi = HALF * (normal.y + 1f)
        val halfVec = (KEY_LIGHT_DIR + viewDir).normalized()
        val spec = max(0f, normal.dot(halfVec)).pow(SPEC_POWER) * SPEC_STRENGTH

        val litR = (base.x * (AMBIENT_R + HEMI_R * hemi + KEY_R * keyDot + FILL_R * fillDot) + spec + rim * RIM_R).coerceIn(0f, 1f)
        val litG = (base.y * (AMBIENT_G + HEMI_G * hemi + KEY_G * keyDot + FILL_G * fillDot) + spec + rim * RIM_G).coerceIn(0f, 1f)
        val litB = (base.z * (AMBIENT_B + HEMI_B * hemi + KEY_B * keyDot + FILL_B * fillDot) + spec + rim * RIM_B).coerceIn(0f, 1f)
        return packArgb((litR * CHANNEL_MAX).toInt(), (litG * CHANNEL_MAX).toInt(), (litB * CHANNEL_MAX).toInt())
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

    private fun isEdgeVisible(a: Int, b: Int): Boolean =
        a in projX.indices && b in projX.indices && projW[a] > CLIP_W_EPS && projW[b] > CLIP_W_EPS

    private fun drawLine3D(ctx: FrameContext, a: Vec3, b: Vec3, argb: Int, depthTest: Boolean) {
        val pA = projectPoint(ctx, a) ?: return
        val pB = projectPoint(ctx, b) ?: return
        drawScreenLine(ctx, pA, pB, argb, depthTest)
    }

    private fun projectPoint(ctx: FrameContext, p: Vec3): ScreenPoint? {
        val vp = ctx.viewProj
        val cw = vp[M30] * p.x + vp[M31] * p.y + vp[M32] * p.z + vp[M33]
        if (cw <= CLIP_W_EPS) return null
        val invW = 1f / cw
        val sx = ((vp[M00] * p.x + vp[M01] * p.y + vp[M02] * p.z + vp[M03]) * invW + 1f) * ctx.width * HALF
        val sy = (1f - (vp[M10] * p.x + vp[M11] * p.y + vp[M12] * p.z + vp[M13]) * invW) * ctx.height * HALF
        val sz = (vp[M20] * p.x + vp[M21] * p.y + vp[M22] * p.z + vp[M23]) * invW
        return ScreenPoint(sx, sy, sz)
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

    private fun packArgb(r: Int, g: Int, b: Int): Int = (BYTE_MASK shl SHIFT_ALPHA) or (r shl SHIFT_RED) or (g shl SHIFT_GREEN) or b

    private companion object {
        const val HALF = 0.5f
        const val THIRD = 1f / 3f
        const val TEN = 10.0
        const val CLIP_W_EPS = 1e-4f
        const val AREA_EPS = 1e-4f
        const val NORMAL_EPS = 1e-8f
        const val WIRE_DEPTH_BIAS = 0.0005f
        const val XRAY_ALPHA = 0.55f
        const val GRID_HALF_LINES = 16
        const val GRID_MAJOR_STRIDE = 5
        const val GRID_DISTANCE_SCALE = 0.25
        const val MIN_GRID_STEP = 0.01
        const val GIZMO_SCALE_RATIO = 0.16f

        const val OFFSET_Y = 4L
        const val OFFSET_Z = 8L
        const val OFFSET_COLOR = 20L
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
        const val SHIFT_BLUE = 16
        const val CHANNEL_MAX = 255f
        const val MIN_ALBEDO = 0.08f
        const val WHITE_EPS = 0.98f

        const val BG_TOP_R = 34f
        const val BG_TOP_G = 38f
        const val BG_TOP_B = 46f
        const val BG_BOT_R = 20f
        const val BG_BOT_G = 23f
        const val BG_BOT_B = 28f

        const val STUDIO_GRAY_R = 0.74f
        const val STUDIO_GRAY_G = 0.76f
        const val STUDIO_GRAY_B = 0.80f
        const val MATCAP_R = 0.82f
        const val MATCAP_G = 0.62f
        const val MATCAP_B = 0.50f
        const val SEL_KEEP_R = 0.85f
        const val SEL_TINT_R = 0.15f
        const val SEL_KEEP_G = 0.88f
        const val SEL_TINT_G = 0.08f
        const val SEL_KEEP_B = 0.82f
        const val SEL_TINT_B = 0.02f

        val KEY_LIGHT_DIR = Vec3(0.577f, 0.660f, 0.480f).normalized()
        val FILL_LIGHT_DIR = Vec3(-0.680f, 0.280f, -0.678f).normalized()
        const val SPEC_POWER = 28f
        const val SPEC_STRENGTH = 0.30f
        const val AMBIENT_R = 0.20f
        const val AMBIENT_G = 0.21f
        const val AMBIENT_B = 0.23f
        const val HEMI_R = 0.14f
        const val HEMI_G = 0.15f
        const val HEMI_B = 0.17f
        const val KEY_R = 0.72f
        const val KEY_G = 0.70f
        const val KEY_B = 0.66f
        const val FILL_R = 0.24f
        const val FILL_G = 0.26f
        const val FILL_B = 0.30f
        const val RIM_R = 0.16f
        const val RIM_G = 0.18f
        const val RIM_B = 0.22f

        const val AXIS_X_COLOR = 0xFFE05252.toInt()
        const val AXIS_Y_COLOR = 0xFF52C76A.toInt()
        const val AXIS_Z_COLOR = 0xFF4B8BE8.toInt()
        const val GRID_MAJOR_COLOR = 0xFF464D59.toInt()
        const val GRID_MINOR_COLOR = 0xFF313742.toInt()
        const val EDGE_SELECTED_COLOR = 0xFFFFAA33.toInt()
        const val EDGE_SEAM_COLOR = 0xFFE55050.toInt()
        const val EDGE_SHARP_COLOR = 0xFF46C8E8.toInt()
        const val WIRE_SELECTED_COLOR = 0xFFFFB866.toInt()
        const val WIRE_DEFAULT_COLOR = 0xFF20252C.toInt()
    }
}
