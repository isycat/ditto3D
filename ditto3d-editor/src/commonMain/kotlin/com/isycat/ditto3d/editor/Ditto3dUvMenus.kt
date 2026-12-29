package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.UvUnwrapMethod
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** UV mode's menus. */
internal object Ditto3dUvMenus {
    fun uvMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val en = Ditto3dModeMenus.canEditMesh(doc)
        val activeMethod = doc.state.uvPrefs.unwrapMethod
        return listOf(
            MenuItem(Labels.uvMarkSeam(), shortcut = "C", enabled = en) { doc.studio.runUvAction("mark-seam") },
            MenuItem(Labels.uvClearSeam(), shortcut = "Del", enabled = en) { doc.studio.runUvAction("clear-seam") },
            MenuItem(Labels.uvAutoSeams(), enabled = en) { doc.studio.runUvAction("seams") },
            MenuItem(Labels.meshSeamsFromIslands(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "seams-islands") },
            MenuItem.SEPARATOR,
            MenuItem("${Labels.uvUnwrap()} (${uvUnwrapMethodLabel(activeMethod)})", shortcut = "U", enabled = en) {
                doc.runUvUnwrap()
            },
            MenuItem(
                label = Labels.uvUnwrapMethod(),
                enabled = en,
                children = listOf(
                    MenuItem(Labels.uvUnwrapPelt(), checked = activeMethod == UvUnwrapMethod.Pelt, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.Pelt)
                    },
                    MenuItem(Labels.uvUnwrapSlim(), checked = activeMethod == UvUnwrapMethod.MinimumStretch, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.MinimumStretch)
                    },
                    MenuItem(Labels.uvUnwrapLscm(), checked = activeMethod == UvUnwrapMethod.AngleBased, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.AngleBased)
                    },
                    MenuItem(Labels.uvSmartProject(), checked = activeMethod == UvUnwrapMethod.SmartProject, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.SmartProject)
                    },
                    MenuItem(Labels.uvFollowQuads(), checked = activeMethod == UvUnwrapMethod.FollowActiveQuads, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.FollowActiveQuads)
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.uvProjectBox(), checked = activeMethod == UvUnwrapMethod.Cube, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.Cube)
                    },
                    MenuItem(Labels.uvProjectCyl(), checked = activeMethod == UvUnwrapMethod.Cylinder, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.Cylinder)
                    },
                    MenuItem(Labels.uvProjectSph(), checked = activeMethod == UvUnwrapMethod.Sphere, enabled = en) {
                        doc.runUvUnwrap(UvUnwrapMethod.Sphere)
                    },
                    MenuItem.SEPARATOR,
                    MenuItem(Labels.meshLightmapPack(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "lightmap") },
                    MenuItem(Labels.uvReset(), enabled = en) { doc.studio.runUvAction("reset") },
                ),
            ),
            MenuItem.SEPARATOR,
            MenuItem(Labels.meshPackUdimTiles(), shortcut = "P", enabled = en) { doc.studio.runUvAction("pack") },
            MenuItem(Labels.uvOrient(), enabled = en) { doc.studio.runUvAction("orient") },
            MenuItem(Labels.meshAverageIslandsScale(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "avg-scale") },
            MenuItem(Labels.uvRelax(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "relax") },
            MenuItem.SEPARATOR,
            MenuItem(Labels.uvMirrorU(), enabled = en) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 0) },
            MenuItem(Labels.uvMirrorV(), enabled = en) { Ditto3dRound3Actions.mirrorSelectedUvs(doc, axis = 1) },
            MenuItem(Labels.meshRandomizeIslands(), enabled = en) { Ditto3dMeshDispatcher.runUvMenuAction(doc, "randomize") },
        )
    }

    fun uvMenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = Labels.macroUv(),
        icon = Icons.Grid,
        enabled = Ditto3dModeMenus.canEditMesh(doc),
        children = uvMenuItems(doc),
    )
}
