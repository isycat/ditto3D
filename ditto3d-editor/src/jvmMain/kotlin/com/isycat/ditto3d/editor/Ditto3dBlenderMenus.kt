package com.isycat.ditto3d.editor

import toolkit.ui.MenuItem

/**
 * Mesh Edit Blender-parity submenus (Normals, Shading, Clean Up, Vertex, Edge, Face, Topology, Select)
 * shared by the document menu bar, right-click viewport context menu, and ActionBar menus.
 */
internal object Ditto3dBlenderMenus {
    private fun canEditMesh(doc: Ditto3dDocument): Boolean = doc.state.activeObject()?.let { !it.locked } == true

    private fun inSubEdit(doc: Ditto3dDocument): Boolean = doc.state.editContext in setOf(
        com.isycat.ditto3d.core.EditContext.Vertex,
        com.isycat.ditto3d.core.EditContext.Edge,
        com.isycat.ditto3d.core.EditContext.Face,
    )

    private fun hasTwoMeshes(doc: Ditto3dDocument): Boolean =
        canEditMesh(doc) && doc.state.order.count { doc.state.objectById(it)?.visible == true } >= 2

    fun normalsSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = "Normals",
            enabled = en,
            children = listOf(
                MenuItem("Recalculate Outside", shortcut = "Shift+N", enabled = en) {
                    Ditto3dBlenderDispatcher.runNormalAction(doc, "outside")
                },
                MenuItem("Recalculate Inside", shortcut = "Ctrl+Shift+N", enabled = en) {
                    Ditto3dBlenderDispatcher.runNormalAction(doc, "inside")
                },
                MenuItem("Flip Normals", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "flip") },
                MenuItem("Reset Vectors", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "reset") },
                MenuItem.SEPARATOR,
                MenuItem("Weighted Normals (Combined)", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "weighted-both") },
                MenuItem("Weighted Normals (Face Area)", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "weighted-area") },
                MenuItem("Weighted Normals (Corner Angle)", enabled = en) {
                    Ditto3dBlenderDispatcher.runNormalAction(doc, "weighted-angle")
                },
                MenuItem("Smooth Normals", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "smooth-n") },
                MenuItem("Spherize Normals", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "spherize") },
            ),
        )
    }

    fun shadingSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = "Shading",
            enabled = en,
            children = listOf(
                MenuItem("Shade Smooth", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "shade-smooth") },
                MenuItem("Shade Flat", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "shade-flat") },
                MenuItem.SEPARATOR,
                MenuItem("Auto-Smooth (30°)", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "auto-30") },
                MenuItem("Auto-Smooth (45°)", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "auto-45") },
                MenuItem("Auto-Smooth (60°)", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "auto-60") },
                MenuItem("Mark Sharp by Angle (45°)", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "sharp-45") },
            ),
        )
    }

    fun cleanUpSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = "Clean Up",
            enabled = en,
            children = listOf(
                MenuItem("Delete Loose", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "delete-loose") },
                MenuItem("Make Planar Faces", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "make-planar") },
                MenuItem("Fill Holes", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "fill-holes") },
                MenuItem("Merge by Distance", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "merge-dist") },
                MenuItem("Limited Dissolve", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "limited-dissolve") },
            ),
        )
    }

    fun vertexSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val sub = en && inSubEdit(doc)
        return MenuItem(
            label = "Vertex",
            enabled = en,
            children = listOf(
                MenuItem("Bevel Vertices", shortcut = "Ctrl+Shift+B", enabled = sub) {
                    Ditto3dBlenderDispatcher.runTopologyAction(doc, "bevel-verts")
                },
                MenuItem("Merge at Center", shortcut = "M", enabled = sub) {
                    Ditto3dBlenderDispatcher.runTopologyAction(doc, "merge-center")
                },
                MenuItem("Merge by Distance", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "merge-dist") },
                MenuItem("Shrink / Fatten", shortcut = "Alt+S", enabled = en) {
                    Ditto3dBlenderDispatcher.runTopologyAction(doc, "shrink-fatten")
                },
                MenuItem("Smooth Vertices", enabled = en) { doc.actions.applyModifier("smooth") },
                MenuItem("Laplacian Smooth", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "laplacian-smooth") },
                MenuItem("Rip Vertices", shortcut = "V", enabled = sub) { Ditto3dRound2Actions.runEditOp(doc, "rip") },
                MenuItem("Connect Vertices", shortcut = "J", enabled = sub) { Ditto3dRound3Actions.connectVertices(doc) },
                MenuItem("Dissolve Vertices", shortcut = "Ctrl+X", enabled = sub) { doc.actions.dissolveActive() },
            ),
        )
    }

    fun edgeSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val sub = en && inSubEdit(doc)
        return MenuItem(
            label = "Edge",
            enabled = en,
            children = listOf(
                MenuItem("Subdivide (Exact)", shortcut = "Ctrl+Shift+S", enabled = en) { doc.actions.subdivideActive() },
                MenuItem("Smooth Subdivide", enabled = en) { doc.actions.smoothSubdivideActive() },
                MenuItem("Un-Subdivide", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "unsubdivide") },
                MenuItem("Bevel Edges", shortcut = "Ctrl+B", enabled = sub) { doc.actions.bevelActive() },
                MenuItem("Bevel Smooth (3 Segments)", enabled = sub) { Ditto3dRound2Actions.runEditOp(doc, "bevel-smooth") },
                MenuItem("Loop Cut", shortcut = "Ctrl+R", enabled = sub) { Ditto3dRound2Actions.runEditOp(doc, "loop-cut") },
                MenuItem("Edge Slide", enabled = sub) { Ditto3dRound2Actions.runEditOp(doc, "edge-slide") },
                MenuItem("Offset Edge Loop", enabled = sub) { Ditto3dRound2Actions.runEditOp(doc, "offset-loop") },
                MenuItem("Edge Split", enabled = sub) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "edge-split") },
                MenuItem("Dissolve Edges", shortcut = "Ctrl+X", enabled = sub) { doc.actions.dissolveActive() },
                MenuItem("Mark Sharp by Angle", enabled = en) { Ditto3dBlenderDispatcher.runNormalAction(doc, "sharp-45") },
            ),
        )
    }

    fun faceSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val sub = en && inSubEdit(doc)
        return MenuItem(
            label = "Face",
            enabled = en,
            children = listOf(
                MenuItem("Extrude Region", shortcut = "E", enabled = sub) { doc.actions.extrudeActive() },
                MenuItem("Extrude Individual", enabled = sub) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "extrude-indiv") },
                MenuItem("Extrude Manifold", enabled = sub) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "extrude-manifold") },
                MenuItem("Inset Faces", shortcut = "I", enabled = sub) { doc.actions.insetActive() },
                MenuItem("Make Face", shortcut = "F", enabled = sub) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "make-face") },
                MenuItem("Grid Fill", enabled = sub) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "grid-fill") },
                MenuItem.SEPARATOR,
                MenuItem("Triangulate Faces", shortcut = "Ctrl+T", enabled = en) {
                    Ditto3dBlenderDispatcher.runTopologyAction(doc, "triangulate")
                },
                MenuItem("Tris to Quads", shortcut = "Alt+J", enabled = en) {
                    Ditto3dBlenderDispatcher.runTopologyAction(doc, "tris-to-quads")
                },
                MenuItem("Beautify Faces", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "beautify") },
                MenuItem("Poke Faces", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "poke") },
                MenuItem("Wireframe Faces", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "wireframe-faces") },
            ),
        )
    }

    fun selectSubmenu(doc: Ditto3dDocument): MenuItem {
        val hasAny = doc.state.order.isNotEmpty()
        val hasActive = doc.state.activeObject() != null
        return MenuItem(
            label = "Select",
            enabled = hasAny,
            children = listOf(
                MenuItem("All", shortcut = "Ctrl+A", enabled = hasAny) { doc.actions.selectAllInContext() },
                MenuItem("Invert", shortcut = "Ctrl+I", enabled = hasActive) { doc.actions.invertSelection() },
                MenuItem("More", shortcut = "Ctrl++", enabled = hasActive) { doc.actions.growSelection() },
                MenuItem("Less", shortcut = "Ctrl+-", enabled = hasActive) { doc.actions.shrinkSelection() },
                MenuItem.SEPARATOR,
                MenuItem("Boundary Edges", enabled = hasActive) { Ditto3dBlenderDispatcher.runSelectAction(doc, "boundary") },
                MenuItem("Edge Ring", enabled = hasActive) { Ditto3dRound2Actions.runEditOp(doc, "sel-ring") },
                MenuItem("Coplanar Faces", enabled = hasActive) { Ditto3dRound2Actions.runEditOp(doc, "sel-coplanar") },
                MenuItem("Triangles (3)", enabled = hasActive) { Ditto3dRound2Actions.runEditOp(doc, "sel-tris") },
                MenuItem("Quads (4)", enabled = hasActive) { Ditto3dRound2Actions.runEditOp(doc, "sel-quads") },
                MenuItem("N-gons (5+)", enabled = hasActive) { Ditto3dRound2Actions.runEditOp(doc, "sel-ngons") },
                MenuItem("Non-Manifold", enabled = hasActive) { Ditto3dBlenderDispatcher.runSelectAction(doc, "non-manifold") },
                MenuItem("Loose Geometry", enabled = hasActive) { Ditto3dBlenderDispatcher.runSelectAction(doc, "loose") },
                MenuItem("Interior Faces", enabled = hasActive) { Ditto3dBlenderDispatcher.runSelectAction(doc, "interior") },
                MenuItem("Checker Deselect", enabled = hasActive) { Ditto3dBlenderDispatcher.runSelectAction(doc, "checker") },
                MenuItem("Mirror Selection (X)", enabled = hasActive) { Ditto3dBlenderDispatcher.runSelectAction(doc, "mirror") },
            ),
        )
    }

    fun meshExtraSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        val boolEn = hasTwoMeshes(doc)
        return MenuItem(
            label = "Topology",
            enabled = en,
            children = listOf(
                MenuItem("Split Selection", shortcut = "Y", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "split") },
                MenuItem("Bisect Plane", enabled = en) { Ditto3dRound2Actions.runEditOp(doc, "bisect") },
                MenuItem("Boolean Cut", enabled = boolEn) { Ditto3dRound3Actions.booleanWithOther(doc, op = 1) },
                MenuItem("Boolean Union", enabled = boolEn) { Ditto3dRound3Actions.booleanWithOther(doc, op = 0) },
                MenuItem("Boolean Intersect", enabled = boolEn) { Ditto3dRound3Actions.booleanWithOther(doc, op = 2) },
                MenuItem("Symmetrize (X)", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "symmetrize") },
                MenuItem("Snap to Symmetry (X)", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "snap-sym") },
                MenuItem("Convex Hull", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "convex-hull") },
                MenuItem.SEPARATOR,
                MenuItem("Origin to Geometry", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "origin-geom") },
                MenuItem("Origin to World", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "origin-world") },
                MenuItem("Apply Transform", enabled = en) { Ditto3dBlenderDispatcher.runTopologyAction(doc, "apply-trs") },
            ),
        )
    }

    fun remeshSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = "Remesh & Subdivision",
            enabled = en,
            children = listOf(
                MenuItem("Voxel Remesh", shortcut = "Ctrl+R", enabled = en) { doc.actions.applyModifier("voxel") },
                MenuItem("Decimate", enabled = en) { doc.actions.applyModifier("decimate") },
                MenuItem("Detail Flood Fill", enabled = en) { doc.actions.dyntopoFloodFill() },
                MenuItem.SEPARATOR,
                MenuItem("Add Multires Level", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "multires-add") },
                MenuItem("Switch to Base Level", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "multires-base") },
            ),
        )
    }

    fun deformSubmenu(doc: Ditto3dDocument): MenuItem {
        val en = canEditMesh(doc)
        return MenuItem(
            label = "Deform & Filter",
            enabled = en,
            children = listOf(
                MenuItem("Solidify", enabled = en) { doc.actions.applyModifier("solidify") },
                MenuItem("Mirror", enabled = en) { doc.actions.applyModifier("mirror") },
                MenuItem("Smooth", enabled = en) { doc.actions.applyModifier("smooth") },
                MenuItem.SEPARATOR,
                MenuItem("Polish Surface", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-smooth") },
                MenuItem("Inflate", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-inflate") },
                MenuItem("Sharpen", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-sharpen") },
                MenuItem("Spherize", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-sphere") },
                MenuItem("Relax Face Groups", enabled = en) { Ditto3dBlenderDispatcher.runSculptMenuAction(doc, "filter-relax") },
                MenuItem("Fair Surface", enabled = en) { doc.actions.sculptFairSurface() },
                MenuItem.SEPARATOR,
                MenuItem("Cloth Drop", enabled = en) { Ditto3dRound3Actions.clothFilter(doc, forceKind = 0) },
                MenuItem("Cloth Inflate", enabled = en) { Ditto3dRound3Actions.clothFilter(doc, forceKind = 1) },
            ),
        )
    }
}
