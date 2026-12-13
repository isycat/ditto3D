package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import toolkit.ui.EditorColors
import toolkit.ui.LocalColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/** Which part of the 3D transform handle the pointer is over or dragging. */
enum class GizmoPartId {
    AxisX,
    AxisY,
    AxisZ,
    PlaneXY,
    PlaneXZ,
    PlaneYZ,
    Center,
}

/** Live angular sweep feedback drawn on the active Rotate ring while dragging. */
data class GizmoRotatePreview(val part: GizmoPartId, val axis: Vec3, val startDir: Vec3, val angleRad: Float)

/** Hit-test query bundle for [ViewportHandles.hitTest]. */
data class GizmoHitQuery(
    val mode: GizmoMode,
    val origin: Vec3,
    val camera: OrbitCamera,
    val widthPx: Int,
    val heightPx: Int,
    val pointerPx: Offset,
)

/**
 * Interactive 3D transform handles matching dittoCAD's `HandleView` / `Gizmo`:
 * screen-constant size at any zoom, Move arrows + planar squares + center knob, Rotate rings,
 * Scale axis cubes, and bright white hover highlighting (`HANDLE_LIT`).
 */
object ViewportHandles {
    private const val AXIS_PX = 82f
    private const val HEAD_PX = 16f
    private const val HEAD_HALF_W = 5.5f
    private const val SHAFT_END_RATIO = 0.6f
    private const val PLANE_MIN = 0.24f
    private const val PLANE_MAX = 0.48f
    private const val RING_SEGMENTS = 48
    private const val RING_SCALE = 0.92f
    private const val HIT_REACH_PX = 14f
    private const val CENTER_RADIUS_PX = 7f
    private const val CENTER_OUTLINE_PAD = 1.5f
    private const val SCALE_CUBE_HALF = 5.5f
    private const val SHAFT_STROKE_PX = 3.0f
    private const val RING_STROKE_PX = 2.8f
    private const val PLANE_FILL_ALPHA = 0.24f
    private const val PLANE_LIT_ALPHA = 0.45f
    private const val PLANE_EDGE_ALPHA = 0.85f
    private const val PLANE_EDGE_STROKE = 1.5f
    private const val OUTLINE_ALPHA = 0.55f
    private const val RING_OUTLINE_ALPHA = 0.45f
    private const val CENTER_OUTLINE_ALPHA = 0.7f
    private const val MIN_CAM_DIST = 0.05f
    private const val END_ON_FADE_START = 0.86f
    private const val END_ON_FADE_END = 0.985f
    private const val PLANE_EDGE_HIDE = 0.16f
    private const val PLANE_EDGE_FULL = 0.36f
    private const val MIN_VISIBLE_ALPHA = 0.04f
    private const val MIN_CLIP_W = 1e-4f
    private const val MIN_SHAFT_LEN = 4f
    private const val MIN_SEG_LEN_SQ = 1e-4f
    private const val MIN_RING_PTS = 3
    private const val QUAD_SIDES = 4
    private const val HALF = 0.5f
    private const val TWO_PI = 2.0 * PI
    private const val AXIS_EPS = 1e-4f
    private const val PLANE_EPS = 1e-5f
    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    private val HANDLE_LIT = Color.White

    private class ScreenFrame(
        val origin: Vec3,
        val camera: OrbitCamera,
        val scale: Float,
        val vp: FloatArray,
        val viewport: Offset,
        val o2: Offset,
    ) {
        val eye: Vec3 = camera.eye
        val viewDir: Vec3 = if (camera.isOrthographic) camera.facing() else (eye - origin).normalized()

        fun project(world: Vec3): Offset? = ViewportHandles.project(world, vp, viewport.x, viewport.y)

        fun axisVisibility(dir: Vec3): Float {
            val align = abs(dir.dot(viewDir))
            return ((END_ON_FADE_END - align) / (END_ON_FADE_END - END_ON_FADE_START)).coerceIn(0f, 1f)
        }

        fun planeVisibility(normal: Vec3): Float {
            val align = abs(normal.dot(viewDir))
            return ((align - PLANE_EDGE_HIDE) / (PLANE_EDGE_FULL - PLANE_EDGE_HIDE)).coerceIn(0f, 1f)
        }
    }

    fun worldScale(camera: OrbitCamera, origin: Vec3, viewportHeightPx: Int): Float {
        val h = max(viewportHeightPx, 1).toFloat()
        val dist = max((origin - camera.eye).length(), MIN_CAM_DIST)
        val worldH = 2f * dist * tan(camera.fovDegrees * HALF * DEG_TO_RAD)
        return (AXIS_PX / h) * worldH
    }

    fun project(world: Vec3, viewProj: FloatArray, width: Float, height: Float): Offset? {
        val cx = viewProj[0] * world.x + viewProj[4] * world.y + viewProj[8] * world.z + viewProj[12]
        val cy = viewProj[1] * world.x + viewProj[5] * world.y + viewProj[9] * world.z + viewProj[13]
        val cw = viewProj[3] * world.x + viewProj[7] * world.y + viewProj[11] * world.z + viewProj[15]
        if (cw <= MIN_CLIP_W) return null
        val ndcX = cx / cw
        val ndcY = cy / cw
        return Offset((ndcX * HALF + HALF) * width, (HALF - ndcY * HALF) * height)
    }

    fun hitTest(query: GizmoHitQuery): GizmoPartId? {
        if (query.mode == GizmoMode.Select || query.widthPx <= 0 || query.heightPx <= 0) return null
        val frame = buildFrame(query.origin, query.camera, query.widthPx.toFloat(), query.heightPx.toFloat()) ?: return null
        if ((query.pointerPx - frame.o2).getDistance() <= HIT_REACH_PX) return GizmoPartId.Center
        return when (query.mode) {
            GizmoMode.Move -> hitTestMove(frame, query.pointerPx)
            GizmoMode.Rotate -> hitTestRotate(frame, query.pointerPx)
            GizmoMode.Scale -> hitTestAxes(frame, query.pointerPx)
            GizmoMode.Select -> null
        }
    }

    private fun buildFrame(origin: Vec3, camera: OrbitCamera, w: Float, h: Float): ScreenFrame? {
        val vp = camera.viewProjectionMatrix(w / h)
        val scale = worldScale(camera, origin, h.toInt())
        val o2 = project(origin, vp, w, h) ?: return null
        return ScreenFrame(origin, camera, scale, vp, Offset(w, h), o2)
    }

    private fun hitTestMove(frame: ScreenFrame, pointer: Offset): GizmoPartId? {
        hitTestAxes(frame, pointer)?.let { return it }
        val planes = listOf(
            Triple(GizmoPartId.PlaneXY, Vec3.UNIT_X to Vec3.UNIT_Y, Vec3.UNIT_Z),
            Triple(GizmoPartId.PlaneXZ, Vec3.UNIT_X to Vec3.UNIT_Z, Vec3.UNIT_Y),
            Triple(GizmoPartId.PlaneYZ, Vec3.UNIT_Y to Vec3.UNIT_Z, Vec3.UNIT_X),
        )
        for ((part, axes, normal) in planes) {
            if (frame.planeVisibility(normal) < MIN_VISIBLE_ALPHA) continue
            val quad = planeQuad(frame, axes.first, axes.second) ?: continue
            if (pointInQuad(pointer, quad)) return part
        }
        return null
    }

    private fun hitTestAxes(frame: ScreenFrame, pointer: Offset): GizmoPartId? {
        var best: GizmoPartId? = null
        var bestDist = HIT_REACH_PX
        val axes = listOf(GizmoPartId.AxisX to Vec3.UNIT_X, GizmoPartId.AxisY to Vec3.UNIT_Y, GizmoPartId.AxisZ to Vec3.UNIT_Z)
        for ((part, dir) in axes) {
            if (frame.axisVisibility(dir) < MIN_VISIBLE_ALPHA) continue
            val tip = frame.project(frame.origin + dir * frame.scale) ?: continue
            val d = distanceToSegment(pointer, frame.o2, tip)
            if (d < bestDist) {
                bestDist = d
                best = part
            }
        }
        return best
    }

    private fun hitTestRotate(frame: ScreenFrame, pointer: Offset): GizmoPartId? {
        var best: GizmoPartId? = null
        var bestDist = HIT_REACH_PX
        val radius = frame.scale * RING_SCALE
        val rings = listOf(
            Triple(GizmoPartId.AxisX, Vec3.UNIT_Y, Vec3.UNIT_Z),
            Triple(GizmoPartId.AxisY, Vec3.UNIT_X, Vec3.UNIT_Z),
            Triple(GizmoPartId.AxisZ, Vec3.UNIT_X, Vec3.UNIT_Y),
        )
        for ((part, u, v) in rings) {
            val pts = ringPoints(frame, u, v, radius)
            for (i in pts.indices) {
                val d = distanceToSegment(pointer, pts[i], pts[(i + 1) % pts.size])
                if (d < bestDist) {
                    bestDist = d
                    best = part
                }
            }
        }
        return best
    }

    @Composable
    fun Overlay(mode: GizmoMode, origin: Vec3?, camera: OrbitCamera, litPart: GizmoPartId?, modifier: Modifier = Modifier) {
        Overlay(mode = mode, origin = origin, cameraProvider = { camera }, litPart = litPart, modifier = modifier)
    }

    @Composable
    fun Overlay(
        mode: GizmoMode,
        origin: Vec3?,
        cameraProvider: () -> OrbitCamera,
        litPart: GizmoPartId?,
        modifier: Modifier = Modifier,
        rotatePreview: GizmoRotatePreview? = null,
    ) {
        if (mode == GizmoMode.Select || origin == null) return
        val colors = LocalColors.current
        Canvas(modifier.fillMaxSize()) {
            if (size.width <= 1f || size.height <= 1f) return@Canvas
            val frame = buildFrame(origin, cameraProvider(), size.width, size.height) ?: return@Canvas
            when (mode) {
                GizmoMode.Move -> drawMoveGizmo(frame, litPart, colors)
                GizmoMode.Rotate -> drawRotateGizmo(frame, litPart, colors, rotatePreview)
                GizmoMode.Scale -> drawAxisArrows(frame, litPart, colors, cubeTip = true)
                GizmoMode.Select -> Unit
            }
            val centerColor = if (litPart == GizmoPartId.Center) HANDLE_LIT else colors.text
            drawCircle(Color.Black.copy(alpha = CENTER_OUTLINE_ALPHA), radius = CENTER_RADIUS_PX + CENTER_OUTLINE_PAD, center = frame.o2)
            drawCircle(centerColor, radius = CENTER_RADIUS_PX, center = frame.o2)
        }
    }

    private fun DrawScope.drawMoveGizmo(frame: ScreenFrame, litPart: GizmoPartId?, colors: EditorColors) {
        val planes = listOf(
            Triple(GizmoPartId.PlaneXY, Vec3.UNIT_X to Vec3.UNIT_Y, Vec3.UNIT_Z to colors.axisZ),
            Triple(GizmoPartId.PlaneXZ, Vec3.UNIT_X to Vec3.UNIT_Z, Vec3.UNIT_Y to colors.axisY),
            Triple(GizmoPartId.PlaneYZ, Vec3.UNIT_Y to Vec3.UNIT_Z, Vec3.UNIT_X to colors.axisX),
        ).sortedByDescending { (_, axes, _) ->
            val mid = frame.origin + (axes.first + axes.second) * (frame.scale * PLANE_MIN)
            (mid - frame.eye).length()
        }
        for ((part, axes, normalAndColor) in planes) {
            val (normal, baseCol) = normalAndColor
            val vis = if (litPart == part) 1f else frame.planeVisibility(normal)
            if (vis < MIN_VISIBLE_ALPHA) continue
            val quad = planeQuad(frame, axes.first, axes.second) ?: continue
            val col = if (litPart == part) HANDLE_LIT else baseCol
            val path = Path().apply {
                moveTo(quad[0].x, quad[0].y)
                lineTo(quad[1].x, quad[1].y)
                lineTo(quad[2].x, quad[2].y)
                lineTo(quad[3].x, quad[3].y)
                close()
            }
            drawPath(path, col.copy(alpha = (if (litPart == part) PLANE_LIT_ALPHA else PLANE_FILL_ALPHA) * vis))
            drawPath(path, col.copy(alpha = PLANE_EDGE_ALPHA * vis), style = Stroke(PLANE_EDGE_STROKE))
        }
        drawAxisArrows(frame, litPart, colors, cubeTip = false)
    }

    private fun DrawScope.drawAxisArrows(frame: ScreenFrame, litPart: GizmoPartId?, colors: EditorColors, cubeTip: Boolean) {
        val axes = listOf(
            Triple(GizmoPartId.AxisX, Vec3.UNIT_X, colors.axisX),
            Triple(GizmoPartId.AxisY, Vec3.UNIT_Y, colors.axisY),
            Triple(GizmoPartId.AxisZ, Vec3.UNIT_Z, colors.axisZ),
        ).sortedByDescending { (_, dir, _) ->
            val mid = frame.origin + dir * (frame.scale * HALF)
            (mid - frame.eye).length()
        }
        for ((part, dir, baseCol) in axes) {
            drawSingleAxisArrow(frame, dir, baseCol, litPart == part, cubeTip)
        }
    }

    private fun DrawScope.drawSingleAxisArrow(frame: ScreenFrame, dir: Vec3, baseCol: Color, lit: Boolean, cubeTip: Boolean) {
        val vis = if (lit) 1f else frame.axisVisibility(dir)
        val tip = if (vis >= MIN_VISIBLE_ALPHA) frame.project(frame.origin + dir * frame.scale) else null
        if (tip == null) return
        val diff = tip - frame.o2
        val len = hypot(diff.x, diff.y)
        if (len < MIN_SHAFT_LEN) return
        val col = (if (lit) HANDLE_LIT else baseCol).copy(alpha = vis)
        val ux = diff.x / len
        val uy = diff.y / len
        val backOff = if (cubeTip) SCALE_CUBE_HALF else HEAD_PX * SHAFT_END_RATIO
        val shaftEnd = Offset(tip.x - ux * backOff, tip.y - uy * backOff)
        drawLine(
            Color.Black.copy(alpha = OUTLINE_ALPHA * vis),
            frame.o2,
            shaftEnd,
            strokeWidth = SHAFT_STROKE_PX + 2f,
            cap = StrokeCap.Round,
        )
        drawLine(col, frame.o2, shaftEnd, strokeWidth = SHAFT_STROKE_PX, cap = StrokeCap.Round)
        if (cubeTip) drawScaleCube(tip, col) else drawArrowHead(tip, ux, uy, col)
    }

    private fun DrawScope.drawScaleCube(tip: Offset, col: Color) {
        val half = SCALE_CUBE_HALF
        val box = Path().apply {
            moveTo(tip.x - half, tip.y - half)
            lineTo(tip.x + half, tip.y - half)
            lineTo(tip.x + half, tip.y + half)
            lineTo(tip.x - half, tip.y + half)
            close()
        }
        drawPath(box, col)
    }

    private fun DrawScope.drawArrowHead(tip: Offset, ux: Float, uy: Float, col: Color) {
        val base = Offset(tip.x - ux * HEAD_PX, tip.y - uy * HEAD_PX)
        val px = -uy * HEAD_HALF_W
        val py = ux * HEAD_HALF_W
        val head = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(base.x + px, base.y + py)
            lineTo(base.x - px, base.y - py)
            close()
        }
        drawPath(head, col)
    }

    private fun DrawScope.drawRotateGizmo(
        frame: ScreenFrame,
        litPart: GizmoPartId?,
        colors: EditorColors,
        rotatePreview: GizmoRotatePreview? = null,
    ) {
        val radius = frame.scale * RING_SCALE
        val rings = listOf(
            Triple(GizmoPartId.AxisX, Vec3.UNIT_Y to Vec3.UNIT_Z, colors.axisX),
            Triple(GizmoPartId.AxisY, Vec3.UNIT_X to Vec3.UNIT_Z, colors.axisY),
            Triple(GizmoPartId.AxisZ, Vec3.UNIT_X to Vec3.UNIT_Y, colors.axisZ),
        )
        for ((part, basis, baseCol) in rings) {
            val pts = ringPoints(frame, basis.first, basis.second, radius)
            if (pts.size < MIN_RING_PTS) continue
            val col = if (litPart == part) HANDLE_LIT else baseCol
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                close()
            }
            drawPath(path, Color.Black.copy(alpha = RING_OUTLINE_ALPHA), style = Stroke(RING_STROKE_PX + 2f))
            drawPath(path, col, style = Stroke(RING_STROKE_PX))
        }
        if (rotatePreview != null) {
            drawRotateSweep(frame, rotatePreview, radius)
        }
    }

    private fun DrawScope.drawRotateSweep(frame: ScreenFrame, preview: GizmoRotatePreview, radius: Float) {
        val axis = preview.axis.normalized()
        val u = preview.startDir.normalized()
        val v = axis.cross(u).normalized()
        val startTip = frame.project(frame.origin + u * radius) ?: return
        val curDir = u * cos(preview.angleRad) + v * sin(preview.angleRad)
        val curTip = frame.project(frame.origin + curDir * radius) ?: return
        val steps = (abs(preview.angleRad) / (PI.toFloat() / RING_SEGMENTS)).toInt().coerceIn(2, RING_SEGMENTS)
        val wedge = Path().apply {
            moveTo(frame.o2.x, frame.o2.y)
            for (i in 0..steps) {
                val a = preview.angleRad * (i.toFloat() / steps.toFloat())
                val p = frame.project(frame.origin + (u * cos(a) + v * sin(a)) * radius) ?: continue
                lineTo(p.x, p.y)
            }
            close()
        }
        drawPath(wedge, HANDLE_LIT.copy(alpha = PLANE_FILL_ALPHA))
        drawLine(HANDLE_LIT.copy(alpha = PLANE_LIT_ALPHA), frame.o2, startTip, strokeWidth = PLANE_EDGE_STROKE)
        drawLine(HANDLE_LIT, frame.o2, curTip, strokeWidth = SHAFT_STROKE_PX, cap = StrokeCap.Round)
        drawCircle(HANDLE_LIT, radius = SCALE_CUBE_HALF, center = curTip)
    }

    private fun planeQuad(frame: ScreenFrame, a: Vec3, b: Vec3): List<Offset>? {
        val p0 = frame.project(frame.origin + a * (frame.scale * PLANE_MIN) + b * (frame.scale * PLANE_MIN)) ?: return null
        val p1 = frame.project(frame.origin + a * (frame.scale * PLANE_MAX) + b * (frame.scale * PLANE_MIN)) ?: return null
        val p2 = frame.project(frame.origin + a * (frame.scale * PLANE_MAX) + b * (frame.scale * PLANE_MAX)) ?: return null
        val p3 = frame.project(frame.origin + a * (frame.scale * PLANE_MIN) + b * (frame.scale * PLANE_MAX)) ?: return null
        return listOf(p0, p1, p2, p3)
    }

    private fun ringPoints(frame: ScreenFrame, u: Vec3, v: Vec3, radius: Float): List<Offset> = (0 until RING_SEGMENTS).mapNotNull { i ->
        val ang = (i.toDouble() / RING_SEGMENTS * TWO_PI).toFloat()
        frame.project(frame.origin + u * (cos(ang) * radius) + v * (sin(ang) * radius))
    }

    private fun distanceToSegment(p: Offset, a: Offset, b: Offset): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val lenSq = abx * abx + aby * aby
        if (lenSq < MIN_SEG_LEN_SQ) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / lenSq).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + abx * t), p.y - (a.y + aby * t))
    }

    private fun pointInQuad(p: Offset, q: List<Offset>): Boolean {
        var pos = 0
        var neg = 0
        for (i in 0 until QUAD_SIDES) {
            val a = q[i]
            val b = q[(i + 1) % QUAD_SIDES]
            val cross = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
            if (cross > 0f) {
                pos++
            } else if (cross < 0f) {
                neg++
            }
        }
        return pos == 0 || neg == 0
    }

    fun axisDirection(part: GizmoPartId): Vec3? = when (part) {
        GizmoPartId.AxisX -> Vec3.UNIT_X
        GizmoPartId.AxisY -> Vec3.UNIT_Y
        GizmoPartId.AxisZ -> Vec3.UNIT_Z
        else -> null
    }

    fun planeNormal(part: GizmoPartId, cameraFacing: Vec3): Vec3 = when (part) {
        GizmoPartId.PlaneXY -> Vec3.UNIT_Z
        GizmoPartId.PlaneXZ -> Vec3.UNIT_Y
        GizmoPartId.PlaneYZ -> Vec3.UNIT_X
        else -> cameraFacing
    }

    fun closestParamOnAxis(rayOrigin: Vec3, rayDir: Vec3, axisOrigin: Vec3, axisDir: Vec3): Float? {
        val across = rayDir.dot(axisDir)
        val apart = 1f - across * across
        if (abs(apart) < AXIS_EPS) return null
        val from = rayOrigin - axisOrigin
        val onRay = rayDir.dot(from)
        val onLine = axisDir.dot(from)
        return (onLine - across * onRay) / apart
    }

    fun intersectPlane(rayOrigin: Vec3, rayDir: Vec3, planeOrigin: Vec3, planeNormal: Vec3): Vec3? {
        val denom = rayDir.dot(planeNormal)
        if (abs(denom) < PLANE_EPS) return null
        val t = (planeOrigin - rayOrigin).dot(planeNormal) / denom
        return if (t > 0f && t.isFinite()) rayOrigin + rayDir * t else null
    }
}
