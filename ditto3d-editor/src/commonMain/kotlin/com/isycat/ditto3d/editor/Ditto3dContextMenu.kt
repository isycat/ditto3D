package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BasicQuickAction
import com.isycat.ditto3d.core.Ditto3dKeys
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private const val MIN_VERTS_FOR_PLANE = 3
private const val MIN_EDGES_FOR_GRID_FILL = 3

/**
 * Context-smart right-click menus for Mesh Edit mode, dispatched by [EditContext]
 * so only domain-relevant operations and selection-driven construction actions appear.
 */
internal object Ditto3dContextMenu {
    fun meshEditMenu(doc: Ditto3dDocument): List<MenuItem> = when (doc.state.editContext) {
        EditContext.Vertex -> vertexMenu(doc)
        EditContext.Edge -> edgeMenu(doc)
        EditContext.Face -> faceMenu(doc)
        else -> objectMenu(doc)
    }

    private fun canEditMesh(doc: Ditto3dDocument): Boolean = doc.state.activeObject()?.let { it.isMesh && !it.locked } == true

    private fun vertexMenu(doc: Ditto3dDocument): List<MenuItem> {
        val v = doc.subSelectionCounts.vertices
        val canEdit = canEditMesh(doc)
        return buildList {
            addVertexSmartActions(doc, v, canEdit)
            add(
                MenuItem(Labels.meshBevelVertices(), shortcut = "Ctrl+Shift+B", enabled = canEdit && v >= 1) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "bevel-verts")
                },
            )
            add(
                MenuItem(Labels.meshMergeAtCenter(), shortcut = "M", enabled = canEdit && v >= 2) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "merge-center")
                },
            )
            add(
                MenuItem(Labels.meshMergeByDistance(), enabled = canEdit) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "merge-dist")
                },
            )
            add(
                MenuItem(Labels.meshRipVertices(), shortcut = "V", enabled = canEdit && v >= 1) {
                    Ditto3dRound2Actions.runEditOp(doc, "rip")
                },
            )
            add(
                MenuItem(Labels.modelingToolSlide(), shortcut = "GG", enabled = canEdit && v >= 1) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Slide)
                },
            )
            add(MenuItem(Labels.meshSmoothVertices(), enabled = canEdit) { doc.actions.applyModifier("smooth") })
            add(
                MenuItem(Labels.meshShrinkFatten(), shortcut = "Alt+S", enabled = canEdit) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "shrink-fatten")
                },
            )
            addSubEditMeshSubmenus(doc)
            addSubEditFooter(doc, Labels.meshDissolveVertices(), canEdit, hasSelection = v >= 1)
        }
    }

    private fun MutableList<MenuItem>.addVertexSmartActions(doc: Ditto3dDocument, v: Int, canEdit: Boolean) {
        when {
            v >= MIN_VERTS_FOR_PLANE -> {
                val planeLabel = if (v == MIN_VERTS_FOR_PLANE) "Plane from 3 Points" else "Plane from $v Points"
                add(MenuItem(planeLabel, enabled = canEdit) { Ditto3dConstructionOps.createPlaneFromSelection(doc) })
                add(
                    MenuItem(Labels.meshMakeFace(), shortcut = "F", enabled = canEdit) {
                        Ditto3dMeshDispatcher.runTopologyAction(doc, "make-face")
                    },
                )
                add(MenuItem(Labels.editConnectVerts(), shortcut = "J", enabled = canEdit) { Ditto3dRound3Actions.connectVertices(doc) })
                add(MenuItem.SEPARATOR)
            }
            v == 2 -> {
                add(MenuItem("Line from 2 Points", enabled = canEdit) { Ditto3dConstructionOps.createLineFromSelection(doc) })
                add(MenuItem(Labels.editConnectVerts(), shortcut = "J", enabled = canEdit) { Ditto3dRound3Actions.connectVertices(doc) })
                add(MenuItem.SEPARATOR)
            }
            v == 1 -> {
                add(MenuItem("Point from Vertex", enabled = canEdit) { Ditto3dConstructionOps.createPointFromSelection(doc) })
                add(MenuItem.SEPARATOR)
            }
        }
    }

    private fun edgeMenu(doc: Ditto3dDocument): List<MenuItem> {
        val e = doc.subSelectionCounts.edges
        val canEdit = canEditMesh(doc)
        return buildList {
            addEdgeSmartActions(doc, e, canEdit)
            add(
                MenuItem(Labels.meshBevelEdges(), shortcut = doc.shortcutHint(Ditto3dKeys.bevel), enabled = canEdit && e >= 1) {
                    doc.actions.bevelActive()
                },
            )
            add(MenuItem("Smooth Bevel", enabled = canEdit && e >= 1) { Ditto3dRound2Actions.runEditOp(doc, "bevel-smooth") })
            add(
                MenuItem(Labels.meshLoopCut(), shortcut = "Ctrl+R", enabled = canEdit) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.LoopCut)
                },
            )
            add(
                MenuItem(Labels.meshEdgeSlide(), shortcut = "GG", enabled = canEdit && e >= 1) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Slide)
                },
            )
            add(
                MenuItem(Labels.modelingToolKnife(), shortcut = "K", enabled = canEdit) {
                    Ditto3dModelingTool.activate(doc, InteractiveModelingTool.Knife)
                },
            )
            add(
                MenuItem(Labels.meshOffsetEdgeLoop(), enabled = canEdit && e >= 1) {
                    Ditto3dRound2Actions.runEditOp(doc, "offset-loop")
                },
            )
            add(
                MenuItem(Labels.meshEdgeSplit(), enabled = canEdit && e >= 1) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "edge-split")
                },
            )
            add(MenuItem(Labels.meshSubdivide(), shortcut = "Ctrl+Shift+S", enabled = canEdit) { doc.actions.subdivideActive() })
            add(
                MenuItem(Labels.meshGridFill(), enabled = canEdit && e >= MIN_EDGES_FOR_GRID_FILL) {
                    Ditto3dModelingTool.runGridFill(doc)
                },
            )
            add(MenuItem(Labels.meshMarkSharp(), enabled = canEdit) { Ditto3dMeshDispatcher.runNormalAction(doc, "sharp-45") })
            addSubEditMeshSubmenus(doc)
            addSubEditFooter(doc, Labels.meshDissolveEdges(), canEdit, hasSelection = e >= 1)
        }
    }

    private fun MutableList<MenuItem>.addEdgeSmartActions(doc: Ditto3dDocument, e: Int, canEdit: Boolean) {
        when {
            e == 1 -> {
                add(MenuItem("Line from Edge", enabled = canEdit) { Ditto3dConstructionOps.createLineFromSelection(doc) })
                add(MenuItem.SEPARATOR)
            }
            e >= 2 -> {
                add(MenuItem("Plane from Edges", enabled = canEdit) { Ditto3dConstructionOps.createPlaneFromSelection(doc) })
                add(MenuItem("Bridge Edge Loops", enabled = canEdit) { Ditto3dModelingTool.runBridgeLoops(doc) })
                add(
                    MenuItem(Labels.meshMakeFace(), shortcut = "F", enabled = canEdit) {
                        Ditto3dMeshDispatcher.runTopologyAction(doc, "make-face")
                    },
                )
                add(MenuItem.SEPARATOR)
            }
        }
    }

    private fun faceMenu(doc: Ditto3dDocument): List<MenuItem> {
        val f = doc.subSelectionCounts.faces
        val canEdit = canEditMesh(doc)
        return buildList {
            add(
                MenuItem(Labels.actionExtrude(), shortcut = doc.shortcutHint(Ditto3dKeys.extrude), enabled = canEdit && f >= 1) {
                    doc.actions.extrudeActive()
                },
            )
            add(
                MenuItem(Labels.meshInsetFaces(), shortcut = doc.shortcutHint(Ditto3dKeys.inset), enabled = canEdit && f >= 1) {
                    doc.actions.insetActive()
                },
            )
            add(
                MenuItem(Labels.actionBevel(), shortcut = doc.shortcutHint(Ditto3dKeys.bevel), enabled = canEdit && f >= 1) {
                    doc.actions.bevelActive()
                },
            )
            if (f >= 1) {
                val planeLabel = if (f == 1) "Plane from Face" else "Plane from Faces"
                add(MenuItem(planeLabel, enabled = canEdit) { Ditto3dConstructionOps.createPlaneFromSelection(doc) })
            }
            add(MenuItem.SEPARATOR)
            add(
                MenuItem(Labels.meshExtrudeIndividual(), enabled = canEdit && f >= 1) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "extrude-indiv")
                },
            )
            add(
                MenuItem(Labels.meshExtrudeManifold(), enabled = canEdit && f >= 1) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "extrude-manifold")
                },
            )
            add(MenuItem(Labels.meshFlipNormals(), enabled = canEdit) { Ditto3dMeshDispatcher.runNormalAction(doc, "flip") })
            add(
                MenuItem(Labels.meshMakePlanarFaces(), enabled = canEdit && f >= 1) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "make-planar")
                },
            )
            add(
                MenuItem(Labels.meshSplitSelection(), shortcut = "Y", enabled = canEdit && f >= 1) {
                    Ditto3dMeshDispatcher.runTopologyAction(doc, "split")
                },
            )
            add(convertFacesSubmenu(doc, canEdit))
            addSubEditMeshSubmenus(doc)
            addSubEditFooter(doc, Labels.inputDissolveFaces(), canEdit, hasSelection = f >= 1)
        }
    }

    private fun convertFacesSubmenu(doc: Ditto3dDocument, canEdit: Boolean): MenuItem = MenuItem(
        label = "Convert Faces",
        enabled = canEdit,
        children = listOf(
            MenuItem(Labels.meshTriangulate(), shortcut = "Ctrl+T", enabled = canEdit) {
                Ditto3dMeshDispatcher.runTopologyAction(doc, "triangulate")
            },
            MenuItem(Labels.actionTrisToQuads(), shortcut = "Alt+J", enabled = canEdit) {
                Ditto3dMeshDispatcher.runTopologyAction(doc, "tris-to-quads")
            },
            MenuItem(Labels.meshBeautifyFaces(), enabled = canEdit) {
                Ditto3dMeshDispatcher.runTopologyAction(doc, "beautify")
            },
            MenuItem(Labels.meshPokeFaces(), enabled = canEdit) {
                Ditto3dMeshDispatcher.runTopologyAction(doc, "poke")
            },
        ),
    )

    private fun objectMenu(doc: Ditto3dDocument): List<MenuItem> {
        val activeObj = doc.state.activeObject()
        val selectedObjs = doc.state.selectedIds.mapNotNull { doc.state.objectById(it) }.ifEmpty { listOfNotNull(activeObj) }
        val selectedMeshes = selectedObjs.filter { it.isMesh }
        val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
        return buildList {
            addObjectSmartActions(doc, selectedObjs, selectedMeshes)
            if (activeObj != null) {
                add(
                    MenuItem(Ditto3dDocument.stripMnemonic(Labels.actionDuplicate()), shortcut = "Ctrl+D") {
                        doc.duplicateActive()
                    },
                )
                add(MenuItem(Labels.actionCopy(), shortcut = "Ctrl+C") { doc.copyActive() })
                if (doc.clipboardIds.isNotEmpty()) {
                    add(MenuItem(Labels.actionPaste(), shortcut = "Ctrl+V") { doc.pasteClipboard() })
                }
                if (basic.isEnabled(BasicQuickAction.Delete)) {
                    add(
                        MenuItem(Ditto3dDocument.stripMnemonic(Labels.actionDelete()), shortcut = "Del") {
                            doc.actions.deleteInContext()
                        },
                    )
                }
            }
            if (selectedMeshes.isNotEmpty()) {
                addObjectMeshSubmenus(doc)
            }
            if (isNotEmpty() && last() != MenuItem.SEPARATOR) {
                add(MenuItem.SEPARATOR)
            }
            if (activeObj == null && doc.clipboardIds.isNotEmpty()) {
                add(MenuItem(Labels.actionPaste(), shortcut = "Ctrl+V") { doc.pasteClipboard() })
            }
            add(addPrimitivesSubmenu(doc))
            addResetViewIfEnabled(doc)
        }
    }

    private fun MutableList<MenuItem>.addObjectSmartActions(
        doc: Ditto3dDocument,
        selectedObjs: List<SceneObjectInfo>,
        selectedMeshes: List<SceneObjectInfo>,
    ) {
        val selectedPlanes = selectedObjs.filter { it.kind == SceneObjectKind.ConstructionPlane }
        val selectedLines = selectedObjs.filter { it.kind == SceneObjectKind.ConstructionLine }
        val hasVisibleMesh = doc.state.order.any { doc.state.objectById(it)?.let { o -> o.isMesh && o.visible } == true }
        val startSize = size
        if (selectedPlanes.size >= 2) {
            add(MenuItem("Line from Plane Intersection") { Ditto3dConstructionOps.createLineFromSelection(doc) })
        }
        if (selectedLines.isNotEmpty() && selectedPlanes.isNotEmpty()) {
            add(MenuItem("Point from Line & Plane") { Ditto3dConstructionOps.createPointFromSelection(doc) })
        }
        val showBoolean = selectedMeshes.size >= 2 || ((selectedPlanes.isNotEmpty() || selectedLines.isNotEmpty()) && hasVisibleMesh)
        if (showBoolean) {
            add(Ditto3dBooleanMenuOps.booleanMenu(doc))
        }
        if (size > startSize) {
            add(MenuItem.SEPARATOR)
        }
    }

    private fun MutableList<MenuItem>.addSubEditMeshSubmenus(doc: Ditto3dDocument) {
        add(MenuItem.SEPARATOR)
        add(normalsSubmenuWithShortcut(doc))
        add(Ditto3dMeshMenus.shadingSubmenu(doc))
        add(Ditto3dMeshMenus.cleanUpSubmenu(doc))
        add(Ditto3dMeshMenus.meshExtraSubmenu(doc))
        add(Ditto3dMeshMenus.remeshSubmenu(doc))
    }

    private fun MutableList<MenuItem>.addObjectMeshSubmenus(doc: Ditto3dDocument) {
        add(MenuItem.SEPARATOR)
        add(Ditto3dMeshMenus.shadingSubmenu(doc))
        add(normalsSubmenuWithShortcut(doc))
        add(originAndTransformSubmenu(doc))
        add(Ditto3dMeshMenus.cleanUpSubmenu(doc))
        add(Ditto3dMeshMenus.meshExtraSubmenu(doc))
        add(Ditto3dMeshMenus.remeshSubmenu(doc))
        add(Ditto3dMeshMenus.deformSubmenu(doc))
    }

    private fun normalsSubmenuWithShortcut(doc: Ditto3dDocument): MenuItem {
        val base = Ditto3dMeshMenus.normalsSubmenu(doc)
        return MenuItem(
            label = base.label,
            shortcut = doc.shortcutHint(Ditto3dKeys.openNormalsMenu),
            icon = base.icon,
            enabled = base.enabled,
            children = base.children,
        )
    }

    private fun originAndTransformSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = "Origin & Transform",
            enabled = en,
            children = listOf(
                MenuItem(Labels.meshApplyTransform(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "apply-trs") },
                MenuItem(Labels.meshOriginToGeometry(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "origin-geom") },
                MenuItem(Labels.meshOriginToWorld(), enabled = en) { Ditto3dMeshDispatcher.runTopologyAction(doc, "origin-world") },
            ),
        )
    }

    private fun MutableList<MenuItem>.addSubEditFooter(
        doc: Ditto3dDocument,
        dissolveLabel: String,
        canEdit: Boolean,
        hasSelection: Boolean,
    ) {
        val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
        add(MenuItem.SEPARATOR)
        if (basic.isEnabled(BasicQuickAction.Dissolve)) {
            add(MenuItem(dissolveLabel, shortcut = "Ctrl+X", enabled = canEdit && hasSelection) { doc.actions.dissolveActive() })
        }
        if (basic.isEnabled(BasicQuickAction.Delete)) {
            add(
                MenuItem(
                    Ditto3dDocument.stripMnemonic(Labels.actionDelete()),
                    shortcut = "Del",
                    enabled = canEdit && hasSelection,
                ) { doc.actions.deleteInContext() },
            )
        }
        add(Ditto3dMeshMenus.selectSubmenu(doc))
        addResetViewIfEnabled(doc)
    }

    private fun MutableList<MenuItem>.addResetViewIfEnabled(doc: Ditto3dDocument) {
        val basic = Ditto3dPreferencesPages.accessibilityPrefs.contextMenu
        if (basic.isEnabled(BasicQuickAction.ResetView)) {
            add(
                MenuItem(Labels.viewReset(), shortcut = doc.shortcutHint(Ditto3dKeys.frameSelection)) {
                    doc.view.frameSelection()
                },
            )
        }
    }
}
