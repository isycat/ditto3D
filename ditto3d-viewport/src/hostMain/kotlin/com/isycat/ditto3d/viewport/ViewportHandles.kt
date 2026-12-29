package com.isycat.ditto3d.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.isycat.compose.ditto.Handle
import com.isycat.compose.ditto.HandlePart
import com.isycat.compose.ditto.MoveHandle
import com.isycat.compose.ditto.RotateRings
import com.isycat.compose.ditto.ScaleHandle
import com.isycat.compose.ditto.handleAt
import com.isycat.compose.ditto.showsHandles
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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
    val density: Float = 1f,
)

/** The handles that move, rotate and scale: the ones shared with dittoCAD. This view drags them its own way. */
object ViewportHandles {
    private const val SWEEP_FILL = 0.24f
    private const val SWEEP_START_ALPHA = 0.45f
    private const val SWEEP_STEPS = 48
    private const val AXIS_EPS = 1e-4f
    private const val PLANE_EPS = 1e-5f

    /** The shared handles' own sizes, seen square on, for what stands on or beside them. */
    private val RING_RADIUS = 51.dp
    private val ARROW = 85.dp
    private val CENTRE = 6.dp
    private val SQUARE_CORNERS = listOf(0.2f to 0.2f, 0.45f to 0.2f, 0.45f to 0.45f, 0.2f to 0.45f)
    private val SWEEP_EDGE = 1.5.dp
    private val SWEEP_LINE = 3.dp
    private val SWEEP_END = 6.dp

    fun hitTest(query: GizmoHitQuery): GizmoPartId? {
        val handle = handle(query.mode, query.origin) ?: return null
        val sight = CameraSight(query.camera, Size(query.widthPx.toFloat(), query.heightPx.toFloat()))
        return Density(query.density).handleAt(listOf(handle), sight, query.pointerPx)?.let { (_, part) -> idOf(part) }
    }

    private fun handle(mode: GizmoMode, origin: Vec3): Handle? = when (mode) {
        GizmoMode.Move -> MoveHandle(HANDLE, origin.shared())
        GizmoMode.Rotate -> RotateRings(HANDLE, origin.shared(), centre = true)
        GizmoMode.Scale -> ScaleHandle(HANDLE, origin.shared())
        GizmoMode.Select -> null
    }

    private fun idOf(part: HandlePart): GizmoPartId = when (part) {
        is HandlePart.Arrow -> AXES[part.axis]
        is HandlePart.Ring -> AXES[part.axis]
        is HandlePart.Square -> PLANES[part.normal]
        HandlePart.Centre -> GizmoPartId.Center
    }

    private fun partOf(id: GizmoPartId, mode: GizmoMode): HandlePart = when (id) {
        in AXES -> AXES.indexOf(id).let { if (mode == GizmoMode.Rotate) HandlePart.Ring(it) else HandlePart.Arrow(it) }
        in PLANES -> HandlePart.Square(PLANES.indexOf(id))
        else -> HandlePart.Centre
    }

    private const val HANDLE = "transform"
    private val AXES = listOf(GizmoPartId.AxisX, GizmoPartId.AxisY, GizmoPartId.AxisZ)

    /** By the axis square to them. */
    private val PLANES = listOf(GizmoPartId.PlaneYZ, GizmoPartId.PlaneXZ, GizmoPartId.PlaneXY)

    /** The point of a handle's [part] that a number stands beside: the end of an arrow, or the right of anything else. */
    fun beside(query: GizmoHitQuery, part: GizmoPartId): Offset? = with(Density(query.density)) {
        val sight = CameraSight(query.camera, Size(query.widthPx.toFloat(), query.heightPx.toFloat()))
        val foot = sight.at(query.origin) ?: return null
        val pixel = sight.unitsPerPixel(query.origin) ?: return foot
        val index = AXES.indexOf(part)
        val across = AXIS_WAYS.filterIndexed { axis, _ -> axis != if (index >= 0) index else PLANES.indexOf(part) }
        val outline = when {
            part == GizmoPartId.Center -> return foot + Offset(CENTRE.toPx(), 0f)
            index < 0 -> SQUARE_CORNERS.map { (a, b) -> (across[0] * a + across[1] * b) * ARROW.toPx() }
            query.mode == GizmoMode.Rotate -> List(SWEEP_STEPS) { step ->
                val angle = 2f * PI.toFloat() * step / SWEEP_STEPS
                (across[0] * cos(angle) + across[1] * sin(angle)) * RING_RADIUS.toPx()
            }
            else -> listOf(AXIS_WAYS[index] * ARROW.toPx())
        }
        outline.mapNotNull { sight.at(query.origin + it * pixel) }.maxByOrNull { it.x } ?: foot
    }

    private val AXIS_WAYS = listOf(Vec3.UNIT_X, Vec3.UNIT_Y, Vec3.UNIT_Z)

    @Composable
    fun Overlay(
        mode: GizmoMode,
        origin: Vec3?,
        cameraProvider: () -> OrbitCamera,
        litPart: GizmoPartId?,
        modifier: Modifier = Modifier,
        rotatePreview: GizmoRotatePreview? = null,
    ) {
        val handle = origin?.let { handle(mode, it) } ?: return
        var size by remember { mutableStateOf(Size.Zero) }
        val lit = litPart?.let { handle.key to partOf(it, mode) }
        val sight = { if (size.minDimension < 1f) null else CameraSight(cameraProvider(), size) }
        Box(modifier.fillMaxSize().onSizeChanged { size = it.toSize() }.showsHandles(listOf(handle), sight, lit)) {
            if (mode == GizmoMode.Rotate && rotatePreview != null) {
                Canvas(Modifier.fillMaxSize()) { sight()?.let { drawRotateSweep(it, origin, rotatePreview) } }
            }
        }
    }

    private fun DrawScope.drawRotateSweep(sight: CameraSight, origin: Vec3, preview: GizmoRotatePreview) {
        val foot = sight.at(origin) ?: return
        val radius = RING_RADIUS.toPx() * (sight.unitsPerPixel(origin) ?: return)
        val u = preview.startDir.normalized()
        val v = preview.axis.normalized().cross(u).normalized()
        fun at(angle: Float) = sight.at(origin + (u * cos(angle) + v * sin(angle)) * radius)
        val start = at(0f) ?: return
        val now = at(preview.angleRad) ?: return
        val steps = (abs(preview.angleRad) / (PI.toFloat() / SWEEP_STEPS)).toInt().coerceIn(2, SWEEP_STEPS)
        val swept = Path().apply {
            moveTo(foot.x, foot.y)
            for (step in 0..steps) at(preview.angleRad * step / steps)?.let { lineTo(it.x, it.y) }
            close()
        }
        drawPath(swept, Color.White.copy(alpha = SWEEP_FILL))
        drawLine(Color.White.copy(alpha = SWEEP_START_ALPHA), foot, start, SWEEP_EDGE.toPx())
        drawLine(Color.White, foot, now, SWEEP_LINE.toPx(), StrokeCap.Round)
        drawCircle(Color.White, SWEEP_END.toPx(), now)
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
