package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.isycat.ditto3d.core.AccessibilityPreferencesState
import com.isycat.ditto3d.core.BrushGesturePreferences
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.core.SavedPreferences
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.GraphGround
import com.isycat.dittomat.materialLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import toolkit.appshell.PreferencesPage
import toolkit.files.Preferences

/**
 * What the user prefers in ditto3D, and the pages of Preferences that change it.
 *
 * AI integrations default strictly to OFF and remain opt-in.
 */
object Ditto3dPreferencesPages {
    private const val STORE_KEY = "ditto3d-preferences"
    private var keeping: Job? = null

    var viewportPrefs: ViewportPreferencesState by mutableStateOf(ViewportPreferencesState())

    init {
        GraphGround.opacity = { viewportPrefs.gridOpacity }
    }

    /** The mode of the scene in the window, whose own settings Preferences shows. */
    var macroMode: MacroMode by mutableStateOf(MacroMode.Model)
    var toolMode: ModelToolMode by mutableStateOf(ModelToolMode.MeshEdit)
    var brushPrefs: BrushPreferencesState by mutableStateOf(BrushPreferencesState())
    var brushGesturePrefs: BrushGesturePreferences by mutableStateOf(BrushGesturePreferences())
    var penPrefs: PenTabletPreferences by mutableStateOf(PenTabletPreferences())
    var accessibilityPrefs: AccessibilityPreferencesState by mutableStateOf(AccessibilityPreferencesState())

    /** Brushes offered on the bar and in More Brushes. Boundary and SceneProject stay out until they work (MESH-18). */
    val SCULPT_BAR_CATALOG: List<BrushKind> = listOf(
        BrushKind.Draw,
        BrushKind.Clay,
        BrushKind.Inflate,
        BrushKind.Smooth,
        BrushKind.Grab,
        BrushKind.Crease,
        BrushKind.Flatten,
        BrushKind.Pinch,
        BrushKind.Remesh,
        BrushKind.Mask,
        BrushKind.ClayStrips,
        BrushKind.DrawSharp,
        BrushKind.Elastic,
        BrushKind.SnakeHook,
        BrushKind.Scrape,
        BrushKind.MultiPlaneScrape,
        BrushKind.Fill,
        BrushKind.Layer,
        BrushKind.Blob,
        BrushKind.Twist,
        BrushKind.Thumb,
        BrushKind.Nudge,
        BrushKind.SlideRelax,
        BrushKind.Cloth,
        BrushKind.Pose,
        BrushKind.FaceSet,
    )

    val DEFAULT_PINNED_SCULPT_BRUSHES: List<BrushKind> = SCULPT_BAR_CATALOG.take(10)

    var pinnedSculptBrushes: List<BrushKind> by mutableStateOf(DEFAULT_PINNED_SCULPT_BRUSHES)

    fun overflowSculptBrushes(): List<BrushKind> = SCULPT_BAR_CATALOG.filter { it !in pinnedSculptBrushes }

    fun movePinnedSculptBrush(fromIndex: Int, toIndex: Int) {
        val current = pinnedSculptBrushes
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val mutable = current.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        pinnedSculptBrushes = mutable.toList()
    }

    fun unpinSculptBrush(kind: BrushKind) {
        val current = pinnedSculptBrushes
        if (current.size <= 1 || kind !in current) return
        pinnedSculptBrushes = current.filter { it != kind }
    }

    fun pinSculptBrush(kind: BrushKind, atIndex: Int = -1) {
        val current = pinnedSculptBrushes
        if (kind in current) return
        val mutable = current.toMutableList()
        val target = if (atIndex in 0..mutable.size) atIndex else mutable.size
        mutable.add(target, kind)
        pinnedSculptBrushes = mutable.toList()
    }

    fun resetPinnedSculptBrushes() {
        pinnedSculptBrushes = DEFAULT_PINNED_SCULPT_BRUSHES
    }

    /**
     * Takes what [store] kept from the last run, the layout of the windows with it, and keeps every change in it from now on. It writes in the background, so that
     * dragging a number never waits for a file.
     */
    fun keepIn(store: Preferences) {
        for (layout in listOf(sceneLayout, materialLayout)) layout.keepIn(store::read, store::write)
        store.read(STORE_KEY)?.let(SavedPreferences::fromText)?.let(::take)
        keeping?.cancel()
        keeping = CoroutineScope(Dispatchers.Default).launch {
            snapshotFlow { current() }.drop(1).conflate().collect { store.write(STORE_KEY, it.toText()) }
        }
    }

    private fun current() = SavedPreferences(
        viewportPrefs,
        penPrefs,
        brushGesturePrefs,
        accessibilityPrefs,
        pinnedSculptBrushes.takeIf { it != DEFAULT_PINNED_SCULPT_BRUSHES }?.map { it.name },
    )

    private fun take(saved: SavedPreferences) {
        viewportPrefs = saved.viewport
        penPrefs = saved.pen
        brushGesturePrefs = saved.brushGesture
        accessibilityPrefs = saved.accessibility
        val pinned = saved.pinnedBrushes?.mapNotNull(::brushOnBar).orEmpty()
        pinnedSculptBrushes = pinned.distinct().ifEmpty { DEFAULT_PINNED_SCULPT_BRUSHES }
    }

    /** The brush that was kept under [name]. Remesh took the place of Simplify. */
    internal fun brushOnBar(name: String): BrushKind? {
        val now = if (name == BrushKind.Simplify.name) BrushKind.Remesh.name else name
        return SCULPT_BAR_CATALOG.firstOrNull { it.name == now }
    }

    fun all(): List<PreferencesPage> = listOf(
        createViewportPreferencesPage(),
        createPenTabletPreferencesPage(),
        createAccessibilityPreferencesPage(),
    )
}
