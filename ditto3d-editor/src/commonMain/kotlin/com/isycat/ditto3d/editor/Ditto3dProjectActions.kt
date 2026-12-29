package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ChannelDataFormat
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.ProjectSettingsState
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch
import toolkit.ui.MenuItem

internal fun documentUtilityMenuItems(doc: Ditto3dDocument): List<MenuItem> = listOf(
    MenuItem(
        label = Ditto3dStrings.utilPrevSelection(),
        shortcut = doc.shortcutHint(Ditto3dKeys.selectionBack),
        enabled = doc.navigation.canGoBack,
    ) { doc.navigation.back() },
    MenuItem(
        label = Ditto3dStrings.utilNextSelection(),
        shortcut = doc.shortcutHint(Ditto3dKeys.selectionForward),
        enabled = doc.navigation.canGoForward,
    ) { doc.navigation.forward() },
    MenuItem(
        label = Ditto3dStrings.utilToggleBloom(),
        checked = doc.state.viewportPrefs.bloom,
    ) { doc.toggleViewportBloom() },
    MenuItem(
        label = Ditto3dStrings.exportMenu(),
    ) { doc.openExportDialog() },
    MenuItem(
        label = Ditto3dStrings.utilProjectSettings(),
    ) { doc.openProjectSettings() },
)

internal fun Ditto3dDocument.updateProjectSettings(transform: (ProjectSettingsState) -> ProjectSettingsState) {
    val next = transform(state.projectSettings)
    if (next == state.projectSettings) return
    state = state.copy(projectSettings = next)
    changedOutsideHistory()
}

internal fun Ditto3dDocument.openProjectSettings() = context.show(projectSettingsTab)

internal fun Ditto3dDocument.openChannelSettings(channelId: String? = null) {
    projectSettingsTab.turnTo(ProjectSettingsDocument.CHANNELS, channelId)
    context.show(projectSettingsTab)
}

internal fun Ditto3dDocument.addDocumentCustomChannel(name: String, format: ChannelDataFormat, defaultValue: Float) {
    val clean = name.trim()
    if (clean.isEmpty()) return
    updateProjectSettings { it.withAddedCustomChannel(clean, format, defaultValue) }
    paint.registerCustomChannel(clean)
}

internal fun Ditto3dDocument.deleteDocumentCustomChannel(name: String) {
    updateProjectSettings { it.withRemovedCustomChannel(name) }
    paint.removeCustomChannel(name)
}

internal fun addPrimitivesSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
    label = Ditto3dStrings.actionMenuAdd(),
    children = listOf(
        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddCube())) { doc.actions.addPrimitive("cube") },
        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddQuadSphere())) { doc.actions.addPrimitive("quadsphere") },
        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddSphere())) { doc.actions.addPrimitive("sphere") },
        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddCylinder())) { doc.actions.addPrimitive("cylinder") },
        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddTorus())) { doc.actions.addPrimitive("torus") },
        MenuItem(Ditto3dDocument.stripMnemonic(Ditto3dStrings.actionAddSculptGrid())) { doc.actions.addPrimitive("grid") },
        MenuItem.SEPARATOR,
        MenuItem(
            label = Ditto3dStrings.actionProceduralMenu(),
            children = listOf(
                MenuItem(Ditto3dStrings.nodeNoiseSphere()) { doc.studio.evaluateNodePreset("noise") },
                MenuItem(Ditto3dStrings.nodeHelixPipe()) { doc.studio.evaluateNodePreset("helix") },
                MenuItem(Ditto3dStrings.nodeScatterCubes()) { doc.studio.evaluateNodePreset("scatter") },
            ),
        ),
        Ditto3dConstructionOps.constructionAddSubmenu(doc),
        MenuItem(Ditto3dStrings.actionAddGroup()) { Ditto3dHierarchyOps.addEmptyGroup(doc) },
        MenuItem(Ditto3dStrings.actionAddSkeleton()) { Ditto3dHierarchyOps.addSkeletonObject(doc) },
    ),
)

internal fun meshContextSubmenus(doc: Ditto3dDocument): List<MenuItem> = listOf(
    Ditto3dMeshMenus.normalsSubmenu(doc),
    Ditto3dMeshMenus.shadingSubmenu(doc),
    Ditto3dMeshMenus.vertexSubmenu(doc),
    Ditto3dMeshMenus.edgeSubmenu(doc),
    Ditto3dMeshMenus.faceSubmenu(doc),
    Ditto3dMeshMenus.cleanUpSubmenu(doc),
    Ditto3dMeshMenus.meshExtraSubmenu(doc),
    Ditto3dBooleanMenuOps.booleanMenu(doc),
    Ditto3dMeshMenus.remeshSubmenu(doc),
    Ditto3dMeshMenus.deformSubmenu(doc),
    shapeKeysSubmenu(doc),
    Ditto3dMeshMenus.selectSubmenu(doc),
)
