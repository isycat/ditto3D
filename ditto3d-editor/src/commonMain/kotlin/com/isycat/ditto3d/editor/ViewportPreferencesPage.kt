package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.DittoWords
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.gridOpacitySetting
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModeShares
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.TopMenuPlacement
import com.isycat.ditto3d.core.ViewportPreferencesState
import com.isycat.ditto3d.core.withBones
import com.isycat.ditto3d.core.withWireframeSet
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.appshell.PreferencesPage
import toolkit.appshell.switchSetting

private val usual = ViewportPreferencesState()
private val FIELD_WIDTH = 120.dp
private const val PERCENT = 100

/** The shared setting's name in the language in use. */
private object GridWords : DittoWords() {
    override val gridOpacity: String get() = Ditto3dStrings.prefGridOpacity()
}

internal fun createViewportPreferencesPage(): PreferencesPage = PreferencesPage.of(
    title = Ditto3dStrings.prefViewportTitle(),
    icon = DittoIcons.Visibility,
    description = Ditto3dStrings.prefViewportDesc(),
    id = "ditto3d.viewport",
    onReset = { Ditto3dPreferencesPages.viewportPrefs = ViewportPreferencesState() },
) {
    val prefs = Ditto3dPreferencesPages.viewportPrefs
    listOf(
        SettingsSection("", viewSettings(prefs)),
        SettingsSection(Ditto3dStrings.prefShading(), shadingSettings(prefs)),
        SettingsSection(Ditto3dStrings.projectUnits(), listOf(unitSetting(prefs))),
        SettingsSection(Ditto3dStrings.prefTopBar(), listOf(topMenuSetting(prefs))),
    )
}

private fun update(change: (ViewportPreferencesState) -> ViewportPreferencesState) {
    Ditto3dPreferencesPages.viewportPrefs = change(Ditto3dPreferencesPages.viewportPrefs)
}

private fun viewSettings(prefs: ViewportPreferencesState): List<Setting> = listOf(
    pick(
        Ditto3dStrings.viewPerspective(),
        "",
        ProjectionMode.entries.map { Option(it, projectionLabel(it)) },
        prefs.projection,
        Start(usual.projection),
    ) { mode -> update { it.copy(projection = mode) } },
    switchSetting(Ditto3dStrings.viewOrthoFaceOn(), "", prefs.orthoWhenFaceOn, usual.orthoWhenFaceOn) { on ->
        update { it.copy(orthoWhenFaceOn = on) }
    },
    choice(
        Ditto3dStrings.viewOrbitAround(),
        "",
        OrbitAbout.entries.map { Choice(it, orbitLabel(it)) },
        prefs.orbitAbout,
        Start(usual.orbitAbout),
    ) { about -> update { it.copy(orbitAbout = about) } },
)

private fun shadingSettings(prefs: ViewportPreferencesState): List<Setting> = listOf(
    choice(
        Ditto3dStrings.shadingStudio(),
        "",
        ShadingMode.entries.map { Choice(it, shadingLabel(it)) },
        prefs.shading,
        Start(usual.shading),
    ) { mode -> update { it.withMaterialShading(mode) } },
    switchSetting(Ditto3dStrings.inspectorFieldGrid(), "", prefs.showGrid, usual.showGrid) { on ->
        update { it.withGrid(on) }
    },
    switchSetting(Ditto3dStrings.prefDynamicGrid(), Ditto3dStrings.prefDynamicGridDesc(), prefs.dynamicGrid, usual.dynamicGrid) { on ->
        update { it.copy(dynamicGrid = on) }
    },
    gridOpacitySetting(prefs.gridOpacity, { opacity -> update { it.copy(gridOpacity = opacity) } }, GridWords),
    switchSetting(Ditto3dStrings.viewBackground(), Ditto3dStrings.prefBackgroundDesc(), prefs.showBackground, usual.showBackground) { on ->
        update { it.copy(showBackground = on) }
    },
    wireframeSetting(prefs),
    bonesSetting(prefs),
)

private fun unitSetting(prefs: ViewportPreferencesState): Setting = choice(
    Ditto3dStrings.projectUnits(),
    Ditto3dStrings.prefUnitsDesc(),
    LengthUnit.METRIC_OPTIONS.map { Choice(it, it.suffix) },
    prefs.lengthUnit.takeIf { it in LengthUnit.METRIC_OPTIONS } ?: LengthUnit.Centimeters,
    Start(usual.lengthUnit),
) { unit -> update { it.copy(lengthUnit = unit) } }

private fun topMenuSetting(prefs: ViewportPreferencesState): Setting = choice(
    Ditto3dStrings.prefTopMenus(),
    Ditto3dStrings.prefTopMenusDesc(),
    listOf(
        Choice(TopMenuPlacement.NextToModePill, Ditto3dStrings.prefTopMenusPill()),
        Choice(TopMenuPlacement.TopLeftAfterHierarchy, Ditto3dStrings.prefTopMenusLeft()),
    ),
    prefs.topMenuPlacement,
    Start(usual.topMenuPlacement),
) { place -> update { it.copy(topMenuPlacement = place) } }

/** The strength of the wireframe in the mode in use. */
private fun wireframeSetting(prefs: ViewportPreferencesState): Setting = shareSetting(
    Ditto3dStrings.viewWireframeOverlay(),
    prefs.wireframe,
    usual.wireframe,
    { macro, tool, share -> withWireframeSet(macro, tool, share) },
) { macro, tool, modifier -> WireframeField(macro, tool, modifier) }

/** The strength of the bones in the mode in use. */
private fun bonesSetting(prefs: ViewportPreferencesState): Setting = shareSetting(
    Ditto3dStrings.viewBones(),
    prefs.bones,
    usual.bones,
    { macro, tool, share -> withBones(macro, tool, share) },
) { macro, tool, modifier -> BonesField(macro, tool, modifier) }

private fun shareSetting(
    name: String,
    shares: ModeShares,
    start: ModeShares,
    set: ViewportPreferencesState.(MacroMode, ModelToolMode, Float) -> ViewportPreferencesState,
    field: @Composable (MacroMode, ModelToolMode, Modifier) -> Unit,
): Setting {
    val macro = Ditto3dPreferencesPages.macroMode
    val tool = Ditto3dPreferencesPages.toolMode
    val first = start.of(macro, tool)
    return Setting(
        name,
        default = "${(first * PERCENT).toInt()}%".takeIf { shares.of(macro, tool) != first },
        onDefault = { update { it.set(macro, tool, first) } },
    ) { field(macro, tool, Modifier.width(FIELD_WIDTH)) }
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
    ShadingMode.SculptClay -> Ditto3dStrings.shadingClay()
    ShadingMode.SolidSimple -> Ditto3dStrings.shadingSolid()
    ShadingMode.MatCap -> Ditto3dStrings.shadingMatcap()
    ShadingMode.Wireframe -> Ditto3dStrings.shadingWireframe()
    ShadingMode.XRay -> Ditto3dStrings.shadingXray()
}
