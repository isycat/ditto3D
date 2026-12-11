package com.isycat.ditto3d.editor

import toolkit.ui.MenuItem

/**
 * Mesh Edit Blender-parity submenus (Normals, Shading, Clean Up, Vertex, Edge, Face, Topology, Select)
 * shared by the document menu bar, right-click viewport context menu, and ActionBar menus.
 */
internal object Ditto3dBlenderMenus {
    fun normalsSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Normals",
        children = listOf(
            MenuItem("Recalculate Outside", shortcut = "Shift+N") { Ditto3dBlenderDispatcher.runNormalAction(doc, "outside") },
            MenuItem("Recalculate Inside", shortcut = "Ctrl+Shift+N") { Ditto3dBlenderDispatcher.runNormalAction(doc, "inside") },
            MenuItem("Flip Normals") { Ditto3dBlenderDispatcher.runNormalAction(doc, "flip") },
            MenuItem("Reset Vectors") { Ditto3dBlenderDispatcher.runNormalAction(doc, "reset") },
            MenuItem.SEPARATOR,
            MenuItem("Weighted Normals (Combined)") { Ditto3dBlenderDispatcher.runNormalAction(doc, "weighted-both") },
            MenuItem("Weighted Normals (Face Area)") { Ditto3dBlenderDispatcher.runNormalAction(doc, "weighted-area") },
            MenuItem("Weighted Normals (Corner Angle)") { Ditto3dBlenderDispatcher.runNormalAction(doc, "weighted-angle") },
            MenuItem("Smooth Normals") { Ditto3dBlenderDispatcher.runNormalAction(doc, "smooth-n") },
            MenuItem("Spherize Normals") { Ditto3dBlenderDispatcher.runNormalAction(doc, "spherize") },
        ),
    )

    fun shadingSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Shading",
        children = listOf(
            MenuItem("Shade Smooth") { Ditto3dBlenderDispatcher.runNormalAction(doc, "shade-smooth") },
            MenuItem("Shade Flat") { Ditto3dBlenderDispatcher.runNormalAction(doc, "shade-flat") },
            MenuItem.SEPARATOR,
            MenuItem("Auto-Smooth (30°)") { Ditto3dBlenderDispatcher.runNormalAction(doc, "auto-30") },
            MenuItem("Auto-Smooth (45°)") { Ditto3dBlenderDispatcher.runNormalAction(doc, "auto-45") },
            MenuItem("Auto-Smooth (60°)") { Ditto3dBlenderDispatcher.runNormalAction(doc, "auto-60") },
            MenuItem("Mark Sharp by Angle (45°)") { Ditto3dBlenderDispatcher.runNormalAction(doc, "sharp-45") },
        ),
    )

    fun cleanUpSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Clean Up",
        children = listOf(
            MenuItem("Delete Loose") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "delete-loose") },
            MenuItem("Make Planar Faces") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "make-planar") },
            MenuItem("Fill Holes") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "fill-holes") },
            MenuItem("Merge by Distance") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "merge-dist") },
            MenuItem("Limited Dissolve") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "limited-dissolve") },
        ),
    )

    fun vertexSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Vertex",
        children = listOf(
            MenuItem("Bevel Vertices", shortcut = "Ctrl+Shift+B") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "bevel-verts") },
            MenuItem("Merge at Center", shortcut = "M") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "merge-center") },
            MenuItem("Merge by Distance") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "merge-dist") },
            MenuItem("Shrink / Fatten", shortcut = "Alt+S") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "shrink-fatten") },
            MenuItem("Smooth Vertices") { doc.actions.applyModifier("smooth") },
            MenuItem("Laplacian Smooth") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "laplacian-smooth") },
            MenuItem("Rip Vertices", shortcut = "V") { Ditto3dRound2Actions.runEditOp(doc, "rip") },
            MenuItem("Connect Vertices", shortcut = "J") { Ditto3dRound3Actions.connectVertices(doc) },
            MenuItem("Dissolve Vertices", shortcut = "Ctrl+X") { doc.actions.dissolveActive() },
        ),
    )

    fun edgeSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Edge",
        children = listOf(
            MenuItem("Subdivide (Exact)", shortcut = "Ctrl+Shift+S") { doc.actions.subdivideActive() },
            MenuItem("Smooth Subdivide") { doc.actions.smoothSubdivideActive() },
            MenuItem("Un-Subdivide") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "unsubdivide") },
            MenuItem("Bevel Edges", shortcut = "Ctrl+B") { doc.actions.bevelActive() },
            MenuItem("Bevel Smooth (3 Segments)") { Ditto3dRound2Actions.runEditOp(doc, "bevel-smooth") },
            MenuItem("Loop Cut", shortcut = "Ctrl+R") { Ditto3dRound2Actions.runEditOp(doc, "loop-cut") },
            MenuItem("Edge Slide") { Ditto3dRound2Actions.runEditOp(doc, "edge-slide") },
            MenuItem("Offset Edge Loop") { Ditto3dRound2Actions.runEditOp(doc, "offset-loop") },
            MenuItem("Edge Split") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "edge-split") },
            MenuItem("Dissolve Edges", shortcut = "Ctrl+X") { doc.actions.dissolveActive() },
            MenuItem("Mark Sharp by Angle") { Ditto3dBlenderDispatcher.runNormalAction(doc, "sharp-45") },
        ),
    )

    fun faceSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Face",
        children = listOf(
            MenuItem("Extrude Region", shortcut = "E") { doc.actions.extrudeActive() },
            MenuItem("Extrude Individual") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "extrude-indiv") },
            MenuItem("Extrude Manifold") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "extrude-manifold") },
            MenuItem("Inset Faces", shortcut = "I") { doc.actions.insetActive() },
            MenuItem("Make Face", shortcut = "F") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "make-face") },
            MenuItem("Grid Fill") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "grid-fill") },
            MenuItem.SEPARATOR,
            MenuItem("Triangulate Faces", shortcut = "Ctrl+T") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "triangulate") },
            MenuItem("Tris to Quads", shortcut = "Alt+J") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "tris-to-quads") },
            MenuItem("Beautify Faces") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "beautify") },
            MenuItem("Poke Faces") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "poke") },
            MenuItem("Wireframe Faces") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "wireframe-faces") },
            MenuItem("Solidify") { doc.actions.applyModifier("solidify") },
        ),
    )

    fun selectSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Select",
        children = listOf(
            MenuItem("All", shortcut = "Ctrl+A") { doc.actions.selectAllInContext() },
            MenuItem("Invert", shortcut = "Ctrl+I") { doc.actions.invertSelection() },
            MenuItem("More", shortcut = "Ctrl++") { doc.actions.growSelection() },
            MenuItem("Less", shortcut = "Ctrl+-") { doc.actions.shrinkSelection() },
            MenuItem.SEPARATOR,
            MenuItem("Boundary Edges") { Ditto3dBlenderDispatcher.runSelectAction(doc, "boundary") },
            MenuItem("Edge Ring") { Ditto3dRound2Actions.runEditOp(doc, "sel-ring") },
            MenuItem("Coplanar Faces") { Ditto3dRound2Actions.runEditOp(doc, "sel-coplanar") },
            MenuItem("Triangles (3)") { Ditto3dRound2Actions.runEditOp(doc, "sel-tris") },
            MenuItem("Quads (4)") { Ditto3dRound2Actions.runEditOp(doc, "sel-quads") },
            MenuItem("N-gons (5+)") { Ditto3dRound2Actions.runEditOp(doc, "sel-ngons") },
            MenuItem("Non-Manifold") { Ditto3dBlenderDispatcher.runSelectAction(doc, "non-manifold") },
            MenuItem("Loose Geometry") { Ditto3dBlenderDispatcher.runSelectAction(doc, "loose") },
            MenuItem("Interior Faces") { Ditto3dBlenderDispatcher.runSelectAction(doc, "interior") },
            MenuItem("Checker Deselect") { Ditto3dBlenderDispatcher.runSelectAction(doc, "checker") },
            MenuItem("Mirror Selection (X)") { Ditto3dBlenderDispatcher.runSelectAction(doc, "mirror") },
        ),
    )

    fun meshExtraSubmenu(doc: Ditto3dDocument): MenuItem = MenuItem(
        label = "Topology",
        children = listOf(
            MenuItem("Split Selection", shortcut = "Y") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "split") },
            MenuItem("Bisect Plane") { Ditto3dRound2Actions.runEditOp(doc, "bisect") },
            MenuItem("Boolean Cut") { Ditto3dRound3Actions.booleanWithOther(doc, op = 1) },
            MenuItem("Boolean Union") { Ditto3dRound3Actions.booleanWithOther(doc, op = 0) },
            MenuItem("Boolean Intersect") { Ditto3dRound3Actions.booleanWithOther(doc, op = 2) },
            MenuItem("Symmetrize (X)") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "symmetrize") },
            MenuItem("Snap to Symmetry (X)") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "snap-sym") },
            MenuItem("Convex Hull") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "convex-hull") },
            MenuItem.SEPARATOR,
            MenuItem("Origin to Geometry") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "origin-geom") },
            MenuItem("Origin to World") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "origin-world") },
            MenuItem("Apply Transform") { Ditto3dBlenderDispatcher.runTopologyAction(doc, "apply-trs") },
        ),
    )
}
