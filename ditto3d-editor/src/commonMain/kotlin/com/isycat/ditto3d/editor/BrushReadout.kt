package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.FloatingContent
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.floating
import com.isycat.ditto3d.core.projectToPixel
import kotlin.math.roundToInt

private const val HALF = 0.5f
private val FROM_RING = 12.dp

/** What the brush is being set to, at the right of its ring. */
@Composable
internal fun BrushReadout(doc: Ditto3dDocument, text: String) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val ring = doc.sculptCursor ?: return@BoxWithConstraints
    val camera = doc.shownCamera
    val side = camera.projectToPixel(ring.center + camera.right() * ring.shownRadius, constraints.maxWidth, constraints.maxHeight)
        ?: return@BoxWithConstraints
    Box(
        Modifier
            .layout { measurable, limits ->
                val label = measurable.measure(limits.copy(minWidth = 0, minHeight = 0))
                layout(limits.maxWidth, limits.maxHeight) {
                    val x = (side.first + FROM_RING.toPx()).roundToInt()
                    label.place(
                        x.coerceAtMost(limits.maxWidth - label.width).coerceAtLeast(0),
                        (side.second - label.height * HALF).roundToInt(),
                    )
                }
            }
            .floating(Floating.Tooltip)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) { FloatingContent { Text(text, style = Ditto.type.small) } }
}
