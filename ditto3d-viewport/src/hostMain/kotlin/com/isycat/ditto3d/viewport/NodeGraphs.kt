package com.isycat.ditto3d.viewport

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.FloatingContent
import com.isycat.compose.ditto.GraphActions
import com.isycat.compose.ditto.GraphLook
import com.isycat.compose.ditto.GraphNode
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NodeGraph
import com.isycat.compose.ditto.NodeWork
import com.isycat.compose.ditto.SocketKind
import com.isycat.compose.ditto.SocketShape
import com.isycat.compose.ditto.ViewEye
import com.isycat.compose.ditto.Wire
import com.isycat.compose.ditto.floating
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** What a node is as wide as. The library allows 160 to 240. */
val GRAPH_NODE_WIDTH = 184.dp

private const val SMALL_GRAPH_ZOOM = 0.68f
private val HOME_IN_SMALL_VIEW = 12.dp
private val HOME_FROM_PANELS = 8.dp
private val HOME_UNDER_BAR = 44.dp
private val MAX_BETWEEN_PRESSES = 300.milliseconds
private const val NODE_HEAD_HEIGHT = 40f
private const val NODE_ROW_HEIGHT = 28f
private val LEGEND_HEIGHT = 30.dp
private val LEGEND_MARK = 10.dp

/** Where a graph that fills the window is looked at. It starts at the first node, clear of the panels. */
@Stable
class GraphPlace {
    val look = GraphLook()
    internal var isHome: Boolean by mutableStateOf(false)

    /** Back to the first node at 100%, as after another graph was loaded. */
    fun goHome() {
        isHome = false
    }
}

/** The nodes and wires of a graph, what is chosen of it, and what is done to it. */
class GraphContent(
    val nodes: List<GraphNode>,
    val wires: List<Wire>,
    val chosen: Set<Any>,
    val actions: GraphActions,
    /** Two quick presses on a node, where that opens it. */
    val onOpen: ((Any) -> Unit)? = null,
    /** What a right press offers, at a place of the canvas and on a node. */
    val menu: (at: Offset, node: Any?) -> List<MenuEntry>,
)

/** Which nodes of a graph are chosen, whose panel shows one of them at most. [result] is the card that has no settings. */
@Stable
class GraphChoice(private val result: Any) {
    private var several: Set<Any> by mutableStateOf(emptySet())

    /** All that is chosen, where the panel shows [shown]. Something else may have chosen that one since. */
    fun with(shown: Any?): Set<Any> {
        val isCurrent = if (shown == null) several.all { it == result } else shown in several
        return if (isCurrent) several else setOfNotNull(shown)
    }

    /** Chooses [nodes], and gives the one for the panel: the one chosen last, which showed [before] until now. */
    fun choose(nodes: Set<Any>, before: Any?): Any? {
        several = nodes
        val settable = nodes.filter { it != result }
        return settable.lastOrNull { it != before } ?: settable.lastOrNull()
    }
}

/** A graph on the shared canvas with the eye of its view menu, as the main view or as the small floating one. */
@Composable
fun GraphView(
    graph: GraphContent,
    place: GraphPlace,
    insets: ViewportHudInsets,
    small: Boolean,
    kinds: List<SocketKind>,
    viewEntries: () -> List<MenuEntry>,
) {
    val density = LocalDensity.current
    val shown = if (small) remember { GraphPlace() } else place
    val gridOpacity = GraphGround.opacity()
    SideEffect { shown.look.gridOpacity = gridOpacity }
    if (!shown.isHome && graph.nodes.isNotEmpty()) {
        SideEffect {
            val corner = with(density) {
                if (small) {
                    Offset(HOME_IN_SMALL_VIEW.toPx(), HOME_IN_SMALL_VIEW.toPx())
                } else {
                    Offset((insets.start + HOME_FROM_PANELS).toPx(), (insets.headsUpTop + HOME_UNDER_BAR).toPx())
                }
            }
            val first = Offset(graph.nodes.minOf { it.at.x }, graph.nodes.minOf { it.at.y })
            shown.look.zoom = if (small) SMALL_GRAPH_ZOOM else 1f
            shown.look.pan = corner - first * (shown.look.zoom * density.density)
            shown.isHome = true
        }
    }
    Box(Modifier.fillMaxSize().background(LocalColors.current.window)) {
        val canvas = Modifier.fillMaxSize().opensNodes(graph, shown.look)
        NodeGraph(
            graph.nodes,
            graph.wires,
            graph.chosen,
            graph.actions,
            canvas,
            shown.look,
            menu = { at, node, _ -> graph.menu(at, node) },
        )
        if (!small) {
            WireLegend(kinds, Modifier.align(Alignment.BottomCenter).padding(bottom = FLOATING_PANEL_GAP))
            ViewEye(Modifier.align(Alignment.BottomEnd).padding(eyePadding(insets)), entries = viewEntries)
        }
    }
}

/** Opens the node under two quick presses, beside what the canvas does with them. */
@Composable
private fun Modifier.opensNodes(graph: GraphContent, look: GraphLook): Modifier {
    val open = graph.onOpen ?: return this
    val presses = remember(look) { QuickPresses(MAX_BETWEEN_PRESSES) }
    return onInitialPress { x, y ->
        val at = look.onCanvas(Offset(x, y))
        val node = graph.nodes.lastOrNull { it.box().contains(at) }?.key
        if (presses.isSecond(node) && node != null) open(node)
    }
}

/** Tells the second of two presses on the same thing, no more than [within] apart. */
internal class QuickPresses(private val within: Duration, private val clock: TimeSource = TimeSource.Monotonic) {
    private var last: Pair<Any, TimeMark>? = null

    fun isSecond(on: Any?): Boolean {
        val before = last
        val isSecond = on != null && before?.first == on && before.second.elapsedNow() <= within
        last = if (on == null || isSecond) null else on to clock.markNow()
        return isSecond
    }
}

private fun GraphNode.box() = Rect(at, Size(width.value, NODE_HEAD_HEIGHT + NODE_ROW_HEIGHT * rows.size))

/** What flows along the wires, by their colours. */
@Composable
private fun WireLegend(kinds: List<SocketKind>, modifier: Modifier) {
    Row(
        modifier.floating(Floating.Bar).height(LEGEND_HEIGHT).keepsPointer().padding(horizontal = 12.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        FloatingContent {
            for (kind in kinds) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val shape = if (kind.shape == SocketShape.Disc) CircleShape else RoundedCornerShape(2.dp)
                    Box(Modifier.size(LEGEND_MARK).background(kind.color, shape))
                    Label(kind.name, style = LocalType.current.small, color = LocalColors.current.text)
                }
            }
        }
    }
}

/** The menu row that adds a node, with the colour of what such a node does. */
fun nodeEntry(name: String, work: NodeWork, onAdd: () -> Unit) = MenuItem(
    text = name,
    picture = { Box(Modifier.size(12.dp).background(work.ground(), RoundedCornerShape(3.dp))) },
    onClick = onAdd,
)

/** The ground that the library gives the head of a node that does this. */
private fun NodeWork.ground(): Color = lerp(NODE_HEAD_BASE, NODE_COLOURS.getValue(this), NODE_HEAD_SHARE)

private val NODE_COLOURS = mapOf(
    NodeWork.Makes to Color(0xFF1F8A70),
    NodeWork.Reads to Color(0xFF8A8433),
    NodeWork.Maths to Color(0xFF5F6885),
    NodeWork.Shapes to Color(0xFFA8681E),
    NodeWork.Changes to Color(0xFFB0486B),
    NodeWork.Joins to Color(0xFF9E3FA8),
    NodeWork.Result to Color(0xFF2E8B57),
)
private val NODE_HEAD_BASE = Color(0xFF15151D)
private const val NODE_HEAD_SHARE = 0.62f
