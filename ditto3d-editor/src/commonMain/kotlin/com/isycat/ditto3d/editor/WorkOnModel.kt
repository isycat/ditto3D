package com.isycat.ditto3d.editor

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.ScreenProjector
import com.isycat.ditto3d.core.ToolLines
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.projector
import com.isycat.ditto3d.viewport.PlaneCut
import com.isycat.ditto3d.viewport.ViewportPalette
import kotlin.math.abs

private const val SHOULDER_AT = 0.18f
private const val SHOULDER_WIDTH = 0.1f
private const val BONE_LENGTH_EPS = 1e-5f
private const val LEAST_CORNERS = 3
private const val BONE_ALPHA = 0.85f
private const val STEEP = 0.9f
private const val GLOW_REACH = 1.5f
private const val GLOW_BEND = 0.55f
private const val GLOW_BEND_SHARE = 0.55f
private const val CONSTRUCTION_GLOW = 0.18f
private const val TOOL_GLOW = 0.3f
private const val NOT_CHOSEN = 0.6f
private const val MATRIX_SIZE = 4
private val BONE_LINE = 1.5.dp
private val BONE_LINK_DASH = 4.dp
private val CUT_LINE = 2.5.dp
private val NEW_LINE = 3.dp
private val OLD_LINE = 1.5.dp
private const val FLOATS_PER_LINE = 6
private const val SECOND_END_OFFSET = 3
private val POINT_RADIUS = 5.dp
private val POINT_LINE = 1.5.dp
private val BONE = Color(0xFF4B4960)
private val POINT_RING = Color(0xFF14131C)

/** A bone to draw. [linkFrom] is the head of the bone it hangs on, when that bone doesn't end where this one starts. */
internal data class BoneOnView(val head: Vec3, val tail: Vec3, val chosen: Boolean = false, val linkFrom: Vec3? = null) {
    /** The corners of the bone's solid: thin at both ends, and thickest near the head. */
    fun corners(): List<Vec3> {
        val along = tail - head
        val length = along.length()
        if (length <= BONE_LENGTH_EPS) return emptyList()
        val (u, v) = across(along * (1f / length))
        val shoulder = head + along * SHOULDER_AT
        val out = length * SHOULDER_WIDTH
        return listOf(head, tail, shoulder + u * out, shoulder - u * out, shoulder + v * out, shoulder - v * out)
    }
}

/** What work in progress adds to the picture: bones, planes that only help to build, and what a tool would cut or move. */
@Composable
internal fun WorkOnModel(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    val chosen = Ditto.colors.primary
    val before = Ditto.colors.outline
    Canvas(modifier) {
        val projector = doc.shownCamera.projector(size.width.toInt(), size.height.toInt()) ?: return@Canvas
        fun onView(point: Vec3): Offset? {
            val px = projector.project(point)
            return if (px.isValid) Offset(px.x, px.y) else null
        }
        for ((data, isChosen) in Ditto3dConstructionOps.collectOverlays(doc.state)) {
            val plane = data as? ConstructionData.Plane ?: continue
            val strength = if (isChosen) CONSTRUCTION_GLOW else CONSTRUCTION_GLOW * NOT_CHOSEN
            glow(plane, ViewportPalette.constructing, strength, ::onView)
        }
        doc.toolPlane()?.let { glow(it, chosen, TOOL_GLOW, ::onView) }
        val share = doc.state.bonesShare()
        if (share > 0f) {
            val bones = Ditto3dHierarchyOps.bonesOnView(doc)
            if (bones.isNotEmpty()) drawBones(bones, chosen, share, projector)
        }
        cutPoints(doc.modelingSession, chosen, ::onView)
        doc.modelingSession.lines?.let { toolLines(it, chosen, before, projector) }
        doc.thingLight.shape?.let { litShape(it, chosen, ::onView) }
    }
}

private class BoneDrawStyle(val chosen: Color, val share: Float, val projector: ScreenProjector, val lineW: Float, dash: Float) {
    val dashEffect: PathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))
    val stroke: Stroke = Stroke(lineW, join = StrokeJoin.Round)
    val shape: Path = Path()
}

private fun DrawScope.drawBones(bones: List<BoneOnView>, chosen: Color, share: Float, projector: ScreenProjector) {
    val style = BoneDrawStyle(chosen, share, projector, BONE_LINE.toPx(), BONE_LINK_DASH.toPx())
    for (bone in bones) {
        if (!bone.chosen) drawBone(bone, style)
    }
    for (bone in bones) {
        if (bone.chosen) drawBone(bone, style)
    }
}

private fun DrawScope.drawBone(bone: BoneOnView, style: BoneDrawStyle) {
    val ink = if (bone.chosen) Color.White else ViewportPalette.textMuted
    val from = bone.linkFrom?.let { style.projector.project(it).takeIf { p -> p.isValid } }
    val head = style.projector.project(bone.head)
    if (from != null && head.isValid) {
        drawLine(ink, Offset(from.x, from.y), Offset(head.x, head.y), style.lineW, pathEffect = style.dashEffect, alpha = style.share)
    }
    val corners = bone.corners()
    if (corners.isEmpty()) return
    val projected = ArrayList<Offset>(corners.size)
    for (corner in corners) {
        val px = style.projector.project(corner)
        if (!px.isValid) return
        projected += Offset(px.x, px.y)
    }
    val outline = outlineOf(projected)
    if (outline.isEmpty()) return
    style.shape.reset()
    style.shape.moveTo(outline[0].x, outline[0].y)
    for (i in 1 until outline.size) style.shape.lineTo(outline[i].x, outline[i].y)
    style.shape.close()
    drawPath(style.shape, if (bone.chosen) style.chosen else BONE, BONE_ALPHA * style.share)
    drawPath(style.shape, ink, style.share, style = style.stroke)
}

/** A plane has no edges: it is strongest at its middle and fades with distance. */
private fun DrawScope.glow(plane: ConstructionData.Plane, color: Color, strength: Float, onView: (Vec3) -> Offset?) {
    val (u, v) = across(plane.normal.normalized())
    val reach = plane.extent * GLOW_REACH
    val middle = onView(plane.origin) ?: return
    val x = (onView(plane.origin + u * reach) ?: return) - middle
    val y = (onView(plane.origin + v * reach) ?: return) - middle
    val lying = Matrix().apply {
        values[0] = x.x
        values[1] = x.y
        values[MATRIX_SIZE] = y.x
        values[MATRIX_SIZE + 1] = y.y
        values[Matrix.TranslateX] = middle.x
        values[Matrix.TranslateY] = middle.y
    }
    val fade = Brush.radialGradient(
        0f to color.copy(alpha = strength),
        GLOW_BEND to color.copy(alpha = strength * GLOW_BEND_SHARE),
        1f to color.copy(alpha = 0f),
        center = Offset.Zero,
        radius = 1f,
    )
    withTransform({ transform(lying) }) { drawCircle(fade, 1f, Offset.Zero) }
}

/** The points placed for a knife cut or a plane and the line through them. The last one is filled. */
private fun DrawScope.cutPoints(session: ModelingToolSession, chosen: Color, onView: (Vec3) -> Offset?) {
    val placed = when (session.tool) {
        InteractiveModelingTool.Knife -> session.knifePoints
        InteractiveModelingTool.Bisect -> session.bisectPoints
        else -> return
    }.mapNotNull(onView)
    for ((from, to) in placed.zipWithNext()) drawLine(chosen, from, to, CUT_LINE.toPx(), StrokeCap.Round)
    placed.forEachIndexed { at, point ->
        drawCircle(if (at == placed.lastIndex) chosen else Color.White, POINT_RADIUS.toPx(), point)
        drawCircle(POINT_RING, POINT_RADIUS.toPx(), point, style = Stroke(POINT_LINE.toPx()))
    }
}

/** The edges as a tool would put them, over thin lines where they lie now. */
private fun DrawScope.toolLines(lines: ToolLines, new: Color, old: Color, projector: ScreenProjector) {
    drawPath(pathOf(lines.old, projector), old, style = Stroke(OLD_LINE.toPx(), cap = StrokeCap.Round))
    drawPath(pathOf(lines.new, projector), new, style = Stroke(NEW_LINE.toPx(), cap = StrokeCap.Round))
}

/** One path along all [lines], which are x, y and z of both ends of each. Ones that reach behind the camera are left out. */
internal fun pathOf(lines: FloatArray, projector: ScreenProjector) = Path().apply {
    var at = 0
    while (at + FLOATS_PER_LINE <= lines.size) {
        val from = projector.project(lines[at], lines[at + 1], lines[at + 2])
        val endAt = at + SECOND_END_OFFSET
        val to = if (from.isValid) projector.project(lines[endAt], lines[endAt + 1], lines[endAt + 2]) else from
        if (from.isValid && to.isValid) {
            moveTo(from.x, from.y)
            lineTo(to.x, to.y)
        }
        at += FLOATS_PER_LINE
    }
}

/** The planes that show where they cross the models: construction, and the one that a cut would follow. */
internal fun Ditto3dDocument.planeCuts(): List<PlaneCut> {
    val construction = Ditto3dConstructionOps.collectOverlays(state).mapNotNull { (data, isChosen) ->
        val color = ViewportPalette.constructing.let { if (isChosen) it else it.copy(alpha = NOT_CHOSEN) }
        (data as? ConstructionData.Plane)?.let { PlaneCut(it.origin, it.normal.normalized(), color) }
    }
    val tool = toolPlane()?.let { PlaneCut(it.origin, it.normal, ViewportPalette.accent, state.activeObjectId) }
    return construction + listOfNotNull(tool)
}

/** Two directions square to [direction] and to each other. */
private fun across(direction: Vec3): Pair<Vec3, Vec3> {
    val aside = if (abs(direction.y) < STEEP) Vec3.UNIT_Y else Vec3.UNIT_X
    val u = aside.cross(direction).normalized()
    return u to direction.cross(u).normalized()
}

/** The points among [points] that a string pulled tight around all of them touches, in order. */
internal fun outlineOf(points: List<Offset>): List<Offset> {
    val sorted = points.distinct().sortedWith(compareBy({ it.x }, { it.y }))
    if (sorted.size < LEAST_CORNERS) return emptyList()
    fun half(along: List<Offset>): List<Offset> {
        val kept = ArrayList<Offset>()
        for (point in along) {
            while (kept.size >= 2 && turn(kept[kept.size - 2], kept.last(), point) <= 0f) kept.removeAt(kept.lastIndex)
            kept += point
        }
        return kept.dropLast(1)
    }
    return half(sorted) + half(sorted.reversed())
}

private fun turn(a: Offset, b: Offset, c: Offset): Float = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
