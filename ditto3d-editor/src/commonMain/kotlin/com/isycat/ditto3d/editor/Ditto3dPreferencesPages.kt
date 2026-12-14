package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.AccessibilityPreferencesState
import com.isycat.ditto3d.core.BrushGesturePreferences
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.InterchangePreferencesState
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.PenTabletPreferences
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.TopMenuPlacement
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.viewport.DittoPillDropdown
import com.isycat.ditto3d.viewport.DittoPillSegmented
import com.isycat.ditto3d.viewport.DittoSettingRow
import com.isycat.ditto3d.viewport.DittoSwitch
import toolkit.appshell.PreferencesPage
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.PreferencesPageHeader
import toolkit.ui.Separator

/**
 * Host-contributed Preferences pages for ditto3D styled with Material 3 controls matching `dittoCAD`:
 * pill switches, pill dropdowns, pill segmented buttons, and capsule sliders (zero duplicate tabs).
 *
 * AI integrations default strictly to OFF and remain opt-in.
 */
object Ditto3dPreferencesPages {
    var viewportPrefs: ViewportPreferencesState by mutableStateOf(ViewportPreferencesState())
    var brushPrefs: BrushPreferencesState by mutableStateOf(BrushPreferencesState())
    var brushGesturePrefs: BrushGesturePreferences by mutableStateOf(BrushGesturePreferences())
    var penPrefs: PenTabletPreferences by mutableStateOf(PenTabletPreferences())
    var accessibilityPrefs: AccessibilityPreferencesState by mutableStateOf(AccessibilityPreferencesState())
    var interchangePrefs: InterchangePreferencesState by mutableStateOf(InterchangePreferencesState())

    val SCULPT_BAR_CATALOG: List<BrushKind> = listOf(
        BrushKind.Draw,
        BrushKind.Clay,
        BrushKind.Inflate,
        BrushKind.Smooth,
        BrushKind.Grab,
        BrushKind.Crease,
        BrushKind.Flatten,
        BrushKind.Pinch,
        BrushKind.Simplify,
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
        BrushKind.Boundary,
        BrushKind.Cloth,
        BrushKind.Pose,
        BrushKind.FaceSet,
        BrushKind.SceneProject,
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

    fun all(): List<PreferencesPage> = listOf(
        viewportPage(),
        createPenTabletPreferencesPage(),
        createAccessibilityPreferencesPage(),
        interchangePage(),
    )

    fun viewportPage(): PreferencesPage = PreferencesPage(
        title = Ditto3dStrings.prefViewportTitle(),
        icon = Icons.Orbit,
        description = Ditto3dStrings.prefViewportDesc(),
        id = "ditto3d.viewport",
    ) { modifier ->
        ViewportPreferencesContent(modifier)
    }

    @androidx.compose.runtime.Composable
    private fun ViewportPreferencesContent(modifier: Modifier) {
        Column(
            modifier = modifier.fillMaxSize().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PreferencesPageHeader(
                resetTip = Ditto3dStrings.prefViewportTitle(),
                enabled = viewportPrefs != ViewportPreferencesState(),
                onReset = { viewportPrefs = ViewportPreferencesState() },
            ) {
                Label(Ditto3dStrings.prefViewportTitle(), style = LocalType.current.heading, color = LocalColors.current.text)
            }
            DittoSettingRow(
                label = Ditto3dStrings.viewPerspective(),
                description = Ditto3dStrings.prefViewportDesc(),
            ) {
                DittoPillDropdown(
                    selected = viewportPrefs.projection,
                    options = ProjectionMode.entries,
                    label = ::projectionLabel,
                    onSelect = { mode -> viewportPrefs = viewportPrefs.copy(projection = mode) },
                )
            }
            DittoSettingRow(label = Ditto3dStrings.viewOrthoFaceOn()) {
                DittoSwitch(
                    checked = viewportPrefs.orthoWhenFaceOn,
                    onCheckedChange = { on -> viewportPrefs = viewportPrefs.copy(orthoWhenFaceOn = on) },
                )
            }
            DittoSettingRow(label = Ditto3dStrings.viewOrbitAround()) {
                DittoPillSegmented(
                    selected = viewportPrefs.orbitAbout,
                    options = OrbitAbout.entries,
                    label = ::orbitLabel,
                    onSelect = { about -> viewportPrefs = viewportPrefs.copy(orbitAbout = about) },
                )
            }
            Separator()
            DittoSettingRow(label = Ditto3dStrings.shadingStudio()) {
                DittoPillSegmented(
                    selected = viewportPrefs.shading,
                    options = ShadingMode.entries,
                    label = ::shadingLabel,
                    onSelect = { mode -> viewportPrefs = viewportPrefs.copy(shading = mode) },
                )
            }
            DittoSettingRow(label = Ditto3dStrings.inspectorFieldGrid()) {
                DittoSwitch(
                    checked = viewportPrefs.showGrid,
                    onCheckedChange = { on -> viewportPrefs = viewportPrefs.copy(showGrid = on) },
                )
            }
            DittoSettingRow(label = Ditto3dStrings.inspectorFieldWireframe()) {
                DittoSwitch(
                    checked = viewportPrefs.showWireframeOverlay,
                    onCheckedChange = { on -> viewportPrefs = viewportPrefs.copy(showWireframeOverlay = on) },
                )
            }
            DittoSettingRow(
                label = "Units",
                description = "Default display and sculpting unit for new documents (can be overridden per document in Project Settings).",
            ) {
                DittoPillSegmented(
                    selected = viewportPrefs.lengthUnit.takeIf { it in LengthUnit.METRIC_OPTIONS } ?: LengthUnit.Centimeters,
                    options = LengthUnit.METRIC_OPTIONS,
                    label = { it.suffix },
                    onSelect = { u -> viewportPrefs = viewportPrefs.copy(lengthUnit = u) },
                )
            }
            Separator()
            DittoSettingRow(
                label = "Top Bar Menus",
                description = "Keep workspace mode tabs centered; place mode menus beside them or top-left after Hierarchy.",
            ) {
                DittoPillSegmented(
                    selected = viewportPrefs.topMenuPlacement,
                    options = TopMenuPlacement.entries,
                    label = { it.label },
                    onSelect = { place -> viewportPrefs = viewportPrefs.copy(topMenuPlacement = place) },
                )
            }
        }
    }

    fun interchangePage(): PreferencesPage = PreferencesPage(
        title = Ditto3dStrings.prefInterchangeTitle(),
        icon = Icons.Link,
        description = Ditto3dStrings.prefInterchangeDesc(),
        id = "ditto3d.interchange",
    ) { modifier ->
        Column(
            modifier = modifier.fillMaxSize().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PreferencesPageHeader(
                resetTip = Ditto3dStrings.prefInterchangeTitle(),
                enabled = interchangePrefs != InterchangePreferencesState(),
                onReset = { interchangePrefs = InterchangePreferencesState() },
            ) {
                Label(Ditto3dStrings.prefInterchangeTitle(), style = LocalType.current.heading, color = LocalColors.current.text)
            }
            DittoSettingRow(
                label = Ditto3dStrings.prefAiOptIn(),
                description = Ditto3dStrings.prefAiOptInDesc(),
            ) {
                DittoSwitch(
                    checked = interchangePrefs.aiFeaturesEnabled,
                    onCheckedChange = { on -> interchangePrefs = interchangePrefs.copy(aiFeaturesEnabled = on) },
                )
            }
        }
    }

    private fun projectionLabel(mode: ProjectionMode): String = when (mode) {
        ProjectionMode.Orthographic -> Ditto3dStrings.viewOrthographic()
        ProjectionMode.Perspective -> Ditto3dStrings.viewPerspective()
        ProjectionMode.PerspectiveWithOrthoFaces -> Ditto3dStrings.viewPerspOrthoFaces()
    }

    private fun orbitLabel(about: OrbitAbout): String = when (about) {
        OrbitAbout.Selection -> Ditto3dStrings.viewOrbitSelection()
        OrbitAbout.Cursor -> Ditto3dStrings.viewOrbitCursor()
        OrbitAbout.View -> Ditto3dStrings.viewOrbitView()
    }

    private fun shadingLabel(mode: ShadingMode): String = when (mode) {
        ShadingMode.StudioPbr -> Ditto3dStrings.shadingStudio()
        ShadingMode.SculptClay -> "Sculpt Clay"
        ShadingMode.SolidSimple -> "Simple Solid"
        ShadingMode.MatCap -> Ditto3dStrings.shadingMatcap()
        ShadingMode.Wireframe -> Ditto3dStrings.shadingWireframe()
        ShadingMode.XRay -> Ditto3dStrings.shadingXray()
    }
}
