package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.CubePlace
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.SecondView
import com.isycat.compose.ditto.SecondViewPlace
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.Tone

/** The small view ends this far above the window's edge, over the tool bar and the status text. */
private val SMALL_VIEW_CLEAR_OF_FOOT = 78.dp
private val SMALLEST_VIEW = DpSize(200.dp, 160.dp)

/** One of the two views of a screen. [content] fills the window, or the small floating view, which it is told. */
class SwapView(val name: String, val smallSize: DpSize, val content: @Composable (small: Boolean) -> Unit)

/** Which of a screen's two views fills the window, and where the small one floats over it. It is kept from run to run under [key]. */
@Stable
class TwoViews(key: String) {
    internal val place = SecondViewPlace(key, SMALLEST_VIEW)

    /** The second view fills the window, and the first one is small. */
    var swapped: Boolean by place::swapped

    /** The small view is there. Its cross closes it, and the menu behind the main view's eye brings it back. */
    var smallShown: Boolean by place::shown

    fun reset() {
        swapped = false
        smallShown = true
        place.putBack()
    }
}

/** The entry that shows or hides the small view, in the menu behind the main view's eye. */
class SecondViewEntry(val name: String, val shown: Boolean, val onToggle: () -> Unit)

/** The entry for the small one of [first] and [second]. */
fun TwoViews.entry(first: String, second: String) = SecondViewEntry(if (swapped) first else second, smallShown) { smallShown = !smallShown }

/**
 * Two views of one document: one fills the window, and the other floats over it at the bottom right, clear of the panels.
 * They swap. The small one is dragged by its heading and sized by its edges, and stays inside the window. [status] stands
 * at the bottom left of the window, whichever view fills it. [over] lies between the two, as the tool [bar] does.
 */
@Composable
fun TwoViewsArea(
    views: TwoViews,
    first: SwapView,
    second: SwapView,
    insets: ViewportHudInsets,
    status: String = "",
    bar: BarPlace? = null,
    over: @Composable BoxScope.() -> Unit = {},
) {
    val main = if (views.swapped) second else first
    val small = if (views.swapped) first else second
    Box(Modifier.fillMaxSize()) {
        key(main.name) { main.content(false) }
        ViewStatus(status, bar)
        over()
        SecondView(
            place = views.place,
            name = small.name,
            modifier = Modifier.keepsPointer(),
            size = small.smallSize,
            rests = PaddingValues(
                start = FLOATING_PANEL_GAP,
                top = insets.headsUpTop,
                end = insets.end + FLOATING_GAP,
                bottom = insets.aboveCube(CubePlace.BottomRight, SMALL_VIEW_CLEAR_OF_FOOT),
            ),
        ) { key(small.name) { small.content(true) } }
    }
}

/** What the view shows, at the bottom left of the window, unless the [bar] of its tools stands there. */
@Composable
fun BoxScope.ViewStatus(status: String, bar: BarPlace? = null) {
    if (status.isEmpty()) return
    StatusLine(listOf(Fact(status, state = Tone.Good)), emptyList(), Modifier.align(Alignment.BottomStart), onView = true, bar = bar)
}
