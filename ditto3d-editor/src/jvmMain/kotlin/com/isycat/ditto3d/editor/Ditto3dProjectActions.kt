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
        label = "Previous Selection",
        shortcut = doc.shortcutHint(Ditto3dKeys.selectionBack),
        enabled = doc.navigation.canGoBack,
    ) { doc.navigation.back() },
    MenuItem(
        label = "Next Selection",
        shortcut = doc.shortcutHint(Ditto3dKeys.selectionForward),
        enabled = doc.navigation.canGoForward,
    ) { doc.navigation.forward() },
    MenuItem(
        label = "Toggle Show FPS",
        checked = doc.state.viewportPrefs.showFps,
    ) { doc.view.toggleShowFps() },
    MenuItem(
        label = "Toggle Bloom",
        checked = doc.state.viewportPrefs.bloom,
    ) { doc.toggleViewportBloom() },
    MenuItem(
        label = "Project Settings...",
    ) { doc.projectSettingsDialog = ProjectSettingsDialogState() },
)

internal fun Ditto3dDocument.toggleViewportBloom() {
    state = state.copy(viewportPrefs = state.viewportPrefs.copy(bloom = !state.viewportPrefs.bloom))
    requestFastRender()
}

internal fun Ditto3dDocument.updateProjectSettings(transform: (ProjectSettingsState) -> ProjectSettingsState) {
    state = state.copy(projectSettings = transform(state.projectSettings))
}

internal fun Ditto3dDocument.openChannelSettings(channelId: String? = null) {
    projectSettingsDialog = ProjectSettingsDialogState(
        section = ProjectSettingsSection.Channels,
        focusedChannelId = channelId,
    )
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

internal fun Ditto3dDocument.clearSubSelectionsForRemoved(removedIds: Set<Long>) {
    val meshIds = removedIds.filter { state.objectById(it)?.isMesh == true }
    if (meshIds.isEmpty()) return
    context.scope.launch {
        actor.runOnKernel { scene ->
            for (meshId in meshIds) {
                scene.edit.clearSelection(meshId, SelectionDomain.Vertex)
                scene.edit.clearSelection(meshId, SelectionDomain.Edge)
                scene.edit.clearSelection(meshId, SelectionDomain.Face)
            }
        }
        requestRender()
    }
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
            label = "Procedural",
            children = listOf(
                MenuItem(Ditto3dStrings.nodeNoiseSphere()) { doc.studio.evaluateNodePreset("noise") },
                MenuItem(Ditto3dStrings.nodeHelixPipe()) { doc.studio.evaluateNodePreset("helix") },
                MenuItem(Ditto3dStrings.nodeScatterCubes()) { doc.studio.evaluateNodePreset("scatter") },
            ),
        ),
        Ditto3dConstructionOps.constructionAddSubmenu(doc),
        MenuItem("Group (Folder)") { Ditto3dHierarchyOps.addEmptyGroup(doc) },
        MenuItem("Skeleton (Armature)") { Ditto3dHierarchyOps.addSkeletonObject(doc) },
    ),
)

internal fun meshContextSubmenus(doc: Ditto3dDocument): List<MenuItem> = listOf(
    Ditto3dBlenderMenus.normalsSubmenu(doc),
    Ditto3dBlenderMenus.shadingSubmenu(doc),
    Ditto3dBlenderMenus.vertexSubmenu(doc),
    Ditto3dBlenderMenus.edgeSubmenu(doc),
    Ditto3dBlenderMenus.faceSubmenu(doc),
    Ditto3dBlenderMenus.cleanUpSubmenu(doc),
    Ditto3dBlenderMenus.meshExtraSubmenu(doc),
    Ditto3dBooleanMenuOps.booleanMenu(doc),
    Ditto3dBlenderMenus.remeshSubmenu(doc),
    Ditto3dBlenderMenus.deformSubmenu(doc),
    Ditto3dBlenderMenus.selectSubmenu(doc),
)
