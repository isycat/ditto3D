package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SculptAutoMaskFlags
import toolkit.ui.Icons
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

/** Sculpt mode's mask, mesh and filter menus. */
internal object Ditto3dSculptMenus {
    /** Sculpt-mode vertex mask items shared by the Mask tool Hold Menu and Sculpt right-click menu. */
    fun sculptMaskMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val en = Ditto3dModeMenus.canEditMesh(doc)
        val maskOn = doc.state.brushPrefs.maskEnabled
        return listOf(
            MenuItem(
                label = Labels.sculptMaskEnabled(),
                shortcut = "Ctrl+Alt+M",
                checked = maskOn,
                enabled = en,
            ) { doc.actions.setSculptMaskEnabled(!maskOn) },
            MenuItem.SEPARATOR,
            maskModeItem(doc, Labels.sculptMaskPaint(), erase = false),
            maskModeItem(doc, Labels.sculptMaskErase(), erase = true),
            MenuItem.SEPARATOR,
            autoMaskMenu(doc),
            MenuItem.SEPARATOR,
            MenuItem(Labels.paintMaskClear(), shortcut = "Alt+M", enabled = en) { doc.actions.sculptMaskOp("clear") },
            MenuItem(Labels.paintMaskInvert(), shortcut = "Ctrl+I", enabled = en) { doc.actions.sculptMaskOp("invert") },
            MenuItem(Labels.brushMaskSmooth(), enabled = en) { doc.actions.sculptMaskOp("smooth") },
            MenuItem(Labels.meshSharpenMask(), enabled = en) { Ditto3dMeshDispatcher.runSculptMenuAction(doc, "mask-sharpen") },
            MenuItem(Labels.sculptMaskGrow(), enabled = en) { doc.actions.sculptMaskOp("grow") },
            MenuItem(Labels.sculptMaskShrink(), enabled = en) { doc.actions.sculptMaskOp("shrink") },
            MenuItem.SEPARATOR,
            MenuItem(Labels.meshMaskByCavity(), enabled = en) { doc.actions.sculptMaskOp("cavity") },
            MenuItem(Labels.meshMaskByTopNormal(), enabled = en) { Ditto3dMeshDispatcher.runSculptMenuAction(doc, "mask-normal") },
            MenuItem.SEPARATOR,
            MenuItem(Labels.meshSliceMask(), enabled = en) { Ditto3dMeshDispatcher.runSculptMenuAction(doc, "mask-slice") },
            MenuItem(Labels.sculptMaskExtract(), enabled = en) { Ditto3dRound2Actions.extractMaskToMesh(doc) },
        )
    }

    /** What the mask brush does. The key that swaps the two stands beside the one that it would bring. */
    private fun maskModeItem(doc: Ditto3dDocument, name: String, erase: Boolean): MenuItem {
        val chosen = doc.state.brushPrefs.maskErase == erase
        return MenuItem(name, shortcut = if (chosen) null else "X", checked = chosen, enabled = Ditto3dModeMenus.canEditMesh(doc)) {
            doc.setMaskErase(erase)
        }
    }

    /** What every sculpt brush leaves alone by itself. */
    private fun autoMaskMenu(doc: Ditto3dDocument): MenuItem {
        val flags = doc.state.brushPrefs.autoMaskFlags
        fun item(name: String, flag: Int) = MenuItem(name, checked = flags and flag != 0) {
            doc.updateBrushPrefs { it.copy(autoMaskFlags = it.autoMaskFlags xor flag) }
        }
        return MenuItem(
            label = Labels.automaskSection(),
            enabled = Ditto3dModeMenus.canEditMesh(doc),
            children = listOf(
                item(Labels.automaskTopology(), SculptAutoMaskFlags.TOPOLOGY),
                item(Labels.automaskFaceGroups(), SculptAutoMaskFlags.FACE_GROUPS),
                item(Labels.automaskBoundary(), SculptAutoMaskFlags.BOUNDARY_EDGES),
                item(Labels.automaskCavity(), SculptAutoMaskFlags.CAVITY),
                item(Labels.automaskFrontFaces(), SculptAutoMaskFlags.FRONT_FACES),
            ),
        )
    }

    private fun faceGroupsMenu(doc: Ditto3dDocument): MenuItem {
        val en = Ditto3dModeMenus.canEditMesh(doc)
        return MenuItem(
            label = Labels.faceGroupsSection(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.faceGroupsAddMask(), enabled = en) { Ditto3dFaceGroupActions.assignFromMask(doc) },
                MenuItem(Labels.faceGroupsLooseIslands(), enabled = en) { Ditto3dFaceGroupActions.initAutoGroups(doc) },
            ),
        )
    }

    /** Sculpt-mode-only vertex mask submenu (used in Sculpt right-click menu). */
    fun sculptMaskMenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = Labels.brushMask(),
        enabled = Ditto3dModeMenus.canEditMesh(doc),
        children = sculptMaskMenuItems(doc),
    )

    /** The levels of detail of the active mesh, and what can be done with them. */
    private fun sculptMultiresMenu(doc: Ditto3dDocument): MenuItem {
        val meshId = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked }?.id
            ?: return MenuItem(Labels.multiresSection(), enabled = false)
        val info = doc.activeMultiresInfo
        val hasLevels = info.maxLevel > 0
        val levels = if (!hasLevels) {
            emptyList()
        } else {
            (0..info.maxLevel).map { level ->
                val name = if (level == 0) Labels.multiresLevelBase() else Labels.multiresLevelItem(level = level)
                MenuItem(name, checked = info.activeLevel == level) { doc.switchMultiresLevel(meshId, level) }
            } + MenuItem.SEPARATOR
        }
        return MenuItem(
            label = if (hasLevels) "${Labels.multiresSection()} (${info.activeLevel}/${info.maxLevel})" else Labels.multiresSection(),
            children = levels + listOf(
                MenuItem(Labels.multiresBtnSubdivide()) { doc.subdivideMultires(meshId) },
                MenuItem(Labels.multiresBtnRebuild()) { doc.rebuildMultires(meshId) },
                MenuItem(Labels.multiresBtnConformBase(), enabled = hasLevels) { doc.conformMultiresBase(meshId) },
                MenuItem(Labels.multiresBtnApplyBase(), enabled = hasLevels) { doc.applyMultiresBase(meshId) },
            ),
        )
    }

    /** What is done to the whole mesh while sculpting. */
    fun sculptMeshMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val en = Ditto3dModeMenus.canEditMesh(doc)
        return listOf(
            MenuItem(Labels.meshVoxelRemeshTool(), enabled = en) { doc.openActionTool(ActionToolKind.VoxelRemesh) },
            MenuItem(Labels.meshDecimateTool(), enabled = en) { doc.openActionTool(ActionToolKind.Decimate) },
            MenuItem(Labels.meshDetailFloodFill(), enabled = en) { doc.actions.dyntopoFloodFill() },
            MenuItem(Ditto3dMeshDispatcher.symmetrizeMenuLabel(doc), enabled = en) {
                Ditto3dMeshDispatcher.runTopologyAction(doc, "symmetrize")
            },
            Ditto3dMeshMenus.shadingSubmenu(doc),
            MenuItem(Labels.meshRecalculateOutside(), shortcut = "Shift+N", enabled = en) {
                Ditto3dMeshDispatcher.runNormalAction(doc, "outside")
            },
            MenuItem(Labels.meshApplyTransform(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "apply-trs") },
            MenuItem.SEPARATOR,
            faceGroupsMenu(doc),
            shapeKeysSubmenu(doc),
            sculptMultiresMenu(doc),
        )
    }

    fun sculptMeshMenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = Labels.actionMenuMesh(),
        icon = Icons.Layers,
        enabled = Ditto3dModeMenus.canEditMesh(doc),
        children = sculptMeshMenuItems(doc),
    )

    /** The filters, each of which opens with its settings before it is applied. */
    fun sculptFilterMenuItems(doc: Ditto3dDocument): List<MenuItem> {
        val en = Ditto3dModeMenus.canEditMesh(doc)
        return listOf(
            MenuItem(
                Labels.sculptFilterTabMesh(),
                enabled = en,
                children = SculptMeshFilterKind.entries.map { kind ->
                    MenuItem(kind.localizedLabel()) { doc.openActionTool(ActionToolKind.MeshFilter) { it.copy(meshFilterKind = kind) } }
                },
            ),
            MenuItem(
                Labels.sculptFilterTabCloth(),
                enabled = en,
                children = SculptClothForceKind.entries.map { kind ->
                    MenuItem(kind.localizedLabel()) { doc.openActionTool(ActionToolKind.ClothFilter) { it.copy(clothForceKind = kind) } }
                },
            ),
            MenuItem(Labels.brushFairSurface(), enabled = en) { doc.actions.sculptFairSurface() },
        )
    }
}

internal fun sculptContextMenu(doc: Ditto3dDocument): List<MenuItem> {
    val canEdit = doc.state.activeObject()?.let { !it.locked } == true
    val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
    return buildList {
        add(Ditto3dSculptMenus.sculptMaskMenu(doc))
        add(Ditto3dSculptMenus.sculptMeshMenu(doc))
        add(MenuItem.SEPARATOR)
        add(MenuItem(Labels.brushMaskClear(), enabled = canEdit) { doc.actions.sculptMaskOp("clear") })
        add(MenuItem(Labels.brushMaskInvert(), enabled = canEdit) { doc.actions.sculptMaskOp("invert") })
        add(MenuItem.SEPARATOR)
        add(MenuItem(Labels.toolModeEdit(), shortcut = "Tab") { doc.setSceneToolMode(ModelToolMode.MeshEdit) })
        if (basic.isEnabled(BasicQuickAction.ResetView)) {
            add(
                MenuItem(Labels.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
                    doc.view.frameSelection()
                },
            )
        }
    }
}
