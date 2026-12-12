package com.isycat.ditto3d.viewport

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.LocalColors
import kotlin.math.abs

private val SCROLL_FADE_HEIGHT = 36.dp
private val SCROLL_STEP_DP = 240.dp
private const val HALFWAY_SHOWN = 0.15f

/**
 * Vertically scrollable column ported directly from dittoCAD's `HintedColumn`:
 * fades content smoothly at top/bottom edges via `BlendMode.DstIn` (so translucent floating
 * panels reveal the 3D scene behind with zero opaque bands and zero scrollbars) and shows
 * centered horizontal-band scroll arrow buttons whenever more content lies above or below.
 */
@Composable
fun HintedScrollColumn(
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    state: ScrollState = rememberScrollState(),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fadedVerticalEnds(state)
                .verticalScroll(state)
                .verticalDragScroll(state)
                .then(contentModifier),
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
        VerticalScrollHintArrow(state, down = false) { state.viewportSize }
        VerticalScrollHintArrow(state, down = true) { state.viewportSize }
    }
}

@Composable
private fun Modifier.fadedVerticalEnds(state: ScrollableState): Modifier {
    val top = animateFloatAsState(if (state.canScrollBackward) 1f else 0f)
    val bottom = animateFloatAsState(if (state.canScrollForward) 1f else 0f)
    return graphicsLayer {
        compositingStrategy = if (top.value > 0f || bottom.value > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val reach = minOf(SCROLL_FADE_HEIGHT.toPx(), size.height * HALF)
        if (top.value > 0f) fadeVerticalEdge(keptAlphaStops(top.value), reach, 0f)
        if (bottom.value > 0f) fadeVerticalEdge(keptAlphaStops(bottom.value), size.height - reach, size.height)
    }
}

private fun DrawScope.fadeVerticalEdge(kept: List<Color>, whole: Float, edge: Float) {
    val low = minOf(whole, edge)
    val reach = abs(edge - whole)
    drawRect(
        brush = Brush.verticalGradient(kept, startY = whole, endY = edge),
        topLeft = Offset(0f, low),
        size = Size(size.width, reach),
        blendMode = BlendMode.DstIn,
    )
}

private fun keptAlphaStops(strength: Float): List<Color> = listOf(
    Color.Black,
    Color.Black.copy(alpha = 1f - (1f - HALFWAY_SHOWN) * strength),
    Color.Black.copy(alpha = 1f - strength),
)

@Composable
private fun BoxScope.VerticalScrollHintArrow(state: ScrollableState, down: Boolean, viewportHeight: () -> Int) {
    val colors = LocalColors.current
    val scope = rememberCoroutineScope()
    val more = if (down) state.canScrollForward else state.canScrollBackward
    val fadePx = with(LocalDensity.current) { SCROLL_FADE_HEIGHT.toPx() }
    val maxStepPx = with(LocalDensity.current) { SCROLL_STEP_DP.toPx() }
    AnimatedVisibility(
        visible = more,
        modifier = Modifier.align(if (down) Alignment.BottomCenter else Alignment.TopCenter).fillMaxWidth(),
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        Box(
            modifier = Modifier.fillMaxWidth().height(SCROLL_FADE_HEIGHT),
            contentAlignment = if (down) Alignment.BottomCenter else Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .scrollable(state, Orientation.Vertical, reverseDirection = true)
                    .hoverable(interaction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = interaction, indication = null) {
                        val step = (viewportHeight() - 2f * fadePx).takeIf { it > 0f }?.coerceAtMost(maxStepPx) ?: maxStepPx
                        scope.launch { state.animateScrollBy(if (down) step else -step) }
                    }
                    .padding(horizontal = 24.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon = if (down) Icons.ChevronDown else Icons.Up,
                    size = 16.dp,
                    tint = if (hovered) colors.accent else colors.textSecondary,
                )
            }
        }
    }
}

private const val HALF = 0.5f
