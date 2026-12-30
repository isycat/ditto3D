package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch

private const val FILL_ALPHA = 0.55f
private const val CORNERS = 3
private val LIT_POINT = 6.dp
private val LIT_LINE = 3.dp
private val LIT_RIM = 6.dp

/** Something that a row of a list stands for. */
internal sealed interface LitThing {
    data class Object(val id: Long) : LitThing

    /** A bone of the active skeleton. */
    data class Bone(val index: Int) : LitThing

    data class Element(val meshId: Long, val domain: SelectionDomain, val index: Int) : LitThing
}

/** Where a lit vertex, edge or face lies: one point, two, or three for each of its triangles. */
internal class LitShape(val domain: SelectionDomain, val points: List<Vec3>)

/** Lights the one thing whose row the pointer is on, through whatever lies over it. */
internal class ThingLight(private val doc: SceneEditorDocument) {
    var thing: LitThing? by mutableStateOf(null)
        private set

    /** Known a moment after the vertex, edge or face it belongs to is lit. */
    var shape: LitShape? by mutableStateOf(null)
        private set

    /** Lights [wanted], or puts it out unless another one is lit by now. [shapeOf] reads where a vertex, edge or face lies. */
    fun show(wanted: LitThing, on: Boolean, shapeOf: suspend (LitThing.Element) -> LitShape) {
        if (!on && thing != wanted) return
        thing = wanted.takeIf { on }
        shape = null
        if (wanted is LitThing.Object) doc.requestFastRender()
        if (wanted !is LitThing.Element || !on) return
        doc.context.scope.launch {
            val read = shapeOf(wanted)
            if (thing == wanted) shape = read
        }
    }
}

/** The objects with an outline: the chosen ones, but only the one that a row lights while there is one. */
internal fun SceneEditorDocument.outlined(snap: SceneDocumentState): Set<Long> =
    (thingLight.thing as? LitThing.Object)?.let { setOf(it.id) } ?: snap.selectedIds

/** Draws a lit vertex, edge or face over the model. */
internal fun DrawScope.litShape(shape: LitShape, color: Color, onView: (Vec3) -> Offset?) {
    val at = shape.points.map(onView)
    when (shape.domain) {
        SelectionDomain.Vertex -> at.firstOrNull()?.let {
            drawCircle(Color.White, LIT_POINT.toPx(), it)
            drawCircle(color, LIT_POINT.toPx() - LIT_LINE.toPx() / 2, it)
        }
        SelectionDomain.Edge -> litLines(Path().apply { line(at.getOrNull(0), at.getOrNull(1)) }, color)
        SelectionDomain.Face -> {
            val fill = Path()
            for ((a, b, c) in at.chunked(CORNERS)) {
                if (a == null || b == null || c == null) continue
                fill.line(a, b)
                fill.lineTo(c.x, c.y)
                fill.close()
            }
            drawPath(fill, color, FILL_ALPHA)
            litLines(Path().apply { rimOf(shape.points).forEach { (from, to) -> line(at[from], at[to]) } }, color)
        }
    }
}

private fun DrawScope.litLines(path: Path, color: Color) {
    for ((ink, width) in listOf(Color.White to LIT_RIM, color to LIT_LINE)) {
        drawPath(path, ink, style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun Path.line(from: Offset?, to: Offset?) {
    if (from == null || to == null) return
    moveTo(from.x, from.y)
    lineTo(to.x, to.y)
}

/** The sides that only one of the triangles has, which are the edges of the face, by where their ends stand among [corners]. */
internal fun rimOf(corners: List<Vec3>): List<Pair<Int, Int>> {
    val sides = corners.indices.map { it to if (it % CORNERS == CORNERS - 1) it - CORNERS + 1 else it + 1 }
    return sides.groupBy { (from, to) -> setOf(corners[from], corners[to]) }.values.mapNotNull { it.singleOrNull() }
}
