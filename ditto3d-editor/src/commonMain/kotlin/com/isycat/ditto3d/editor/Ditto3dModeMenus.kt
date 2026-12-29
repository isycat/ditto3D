package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import toolkit.ui.MenuItem

/**
 * Menu entries picked by the current mode. Each mode's own menus live in [Ditto3dSculptMenus],
 * [Ditto3dUvMenus], [Ditto3dRigMenus] and [Ditto3dMeshMenus].
 */
internal object Ditto3dModeMenus {
    fun canEditMesh(doc: Ditto3dDocument): Boolean = doc.state.activeObject()?.let { it.isMesh && !it.locked } == true

    fun contextMenuExtras(doc: Ditto3dDocument): List<MenuItem> = when (doc.state.macroMode) {
        MacroMode.Uv -> Ditto3dUvMenus.uvMenuItems(doc)
        MacroMode.Rig -> Ditto3dRigMenus.rigMenus(doc)
        MacroMode.Nodes -> emptyList()
        MacroMode.Model -> when (doc.state.toolMode) {
            ModelToolMode.MeshEdit -> listOf(
                Ditto3dMeshMenus.normalsSubmenu(doc),
                Ditto3dMeshMenus.shadingSubmenu(doc),
                Ditto3dMeshMenus.vertexSubmenu(doc),
                Ditto3dMeshMenus.edgeSubmenu(doc),
                Ditto3dMeshMenus.faceSubmenu(doc),
                Ditto3dMeshMenus.cleanUpSubmenu(doc),
                Ditto3dMeshMenus.meshExtraSubmenu(doc),
                Ditto3dMeshMenus.selectSubmenu(doc),
            )
            ModelToolMode.Sculpt -> emptyList()
            ModelToolMode.Paint -> emptyList()
        }
    }
}
