package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.getSelectedIndices
import com.isycat.ditto3d.kernel.selectBoundaryEdges
import com.isycat.ditto3d.kernel.selectByTrait
import com.isycat.ditto3d.kernel.selectCheckerDeselect
import com.isycat.ditto3d.kernel.selectEdgeLoop
import com.isycat.ditto3d.kernel.selectEdgeRingNth
import com.isycat.ditto3d.kernel.selectFacesBySides
import com.isycat.ditto3d.kernel.selectLinkedDelimited
import com.isycat.ditto3d.kernel.selectLinkedFlatFaces
import com.isycat.ditto3d.kernel.selectLoopInnerRegion
import com.isycat.ditto3d.kernel.selectMirror
import com.isycat.ditto3d.kernel.selectRandom
import com.isycat.ditto3d.kernel.selectRegionBoundaryLoop
import com.isycat.ditto3d.kernel.selectSideOfActive
import com.isycat.ditto3d.kernel.selectSimilar
import kotlinx.coroutines.launch
import toolkit.ui.MenuItem

private const val SIMILAR_VERT_NORMAL = 0
private const val SIMILAR_VERT_FACES = 1
private const val SIMILAR_VERT_VALENCE = 2
private const val SIMILAR_EDGE_LEN = 10
private const val SIMILAR_EDGE_DIR = 11
private const val SIMILAR_EDGE_FACES = 12
private const val SIMILAR_EDGE_SEAM = 16
private const val SIMILAR_EDGE_SHARP = 17
private const val SIMILAR_FACE_NORMAL = 20
private const val SIMILAR_FACE_AREA = 21
private const val SIMILAR_FACE_PERIM = 22
private const val SIMILAR_FACE_SIDES = 23
private const val SIMILAR_FACE_COPLANAR = 24
private const val SIMILAR_FACE_MATERIAL = 25
private const val SIMILAR_FACE_SET = 26

private const val TRAIT_NON_MANIFOLD = 0
private const val TRAIT_BOUNDARY_RIM = 1
private const val TRAIT_LOOSE = 2
private const val TRAIT_INTERIOR = 3
private const val TRAIT_POLES = 4
private const val TRAIT_SHARP_EDGES = 5
private const val TRAIT_SEAM_EDGES = 6
private const val SHARP_ANGLE_30_RAD = 0.5235988f
private const val FLAT_ANGLE_10_RAD = 0.1745329f
private const val RANDOM_RATIO = 0.5f
private const val DELIMIT_SEAM = 1
private const val DELIMIT_SHARP = 2
private const val DELIMIT_MATERIAL = 4
private const val TRI_SIDES = 3
private const val QUAD_SIDES = 4
private const val POLE_MIN_EDGES = 5f
private const val NGON_MIN = 5
private const val NGON_MAX = 64

/**
 * Full Blender-parity Edit-mode `Select` menu and multi-mesh selection runner backed by `dittomesh::selection`.
 */
internal object Ditto3dSelectMenuOps {
    private fun selectedMeshIds(doc: Ditto3dDocument): List<Long> {
        val raw = doc.state.selectedIds.ifEmpty { setOfNotNull(doc.state.activeObjectId) }
        return raw.filter { doc.state.objectById(it)?.kind == SceneObjectKind.Mesh }
    }

    private fun activeDomain(doc: Ditto3dDocument): SelectionDomain = when (doc.state.editContext) {
        EditContext.Vertex -> SelectionDomain.Vertex
        EditContext.Edge -> SelectionDomain.Edge
        else -> SelectionDomain.Face
    }

    private fun runOnMeshes(doc: Ditto3dDocument, label: String, op: (DittoScene, Long, SelectionDomain) -> Unit) {
        val ids = selectedMeshIds(doc)
        if (ids.isEmpty()) return
        val domain = activeDomain(doc)
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                for (id in ids) {
                    scene.setMode(id, MeshMode.Edit)
                    op(scene, id, domain)
                }
            }
            doc.announce(label)
            doc.requestRender()
        }
    }

    fun selectNoneInContext(doc: Ditto3dDocument) {
        val ctx = doc.state.editContext
        if (ctx in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)) {
            runOnMeshes(doc, "Select None") { s, id, dom -> s.edit.clearSelection(id, dom) }
        } else {
            doc.state = doc.state.withSelection(emptySet())
            doc.requestRender()
        }
    }

    fun buildSelectMenu(doc: Ditto3dDocument): MenuItem {
        val hasAny = doc.state.order.isNotEmpty()
        val hasMesh = selectedMeshIds(doc).isNotEmpty()
        return MenuItem(
            label = "Select",
            enabled = hasAny,
            children = listOf(
                MenuItem("All", shortcut = "Ctrl+A", enabled = hasAny) { doc.actions.selectAllInContext() },
                MenuItem("None", shortcut = "Alt+A", enabled = hasAny) { selectNoneInContext(doc) },
                MenuItem("Invert", shortcut = "Ctrl+I", enabled = hasMesh) { doc.actions.invertSelection() },
                MenuItem.SEPARATOR,
                MenuItem("More", shortcut = "Ctrl++", enabled = hasMesh) { doc.actions.growSelection() },
                MenuItem("Less", shortcut = "Ctrl+-", enabled = hasMesh) { doc.actions.shrinkSelection() },
                MenuItem.SEPARATOR,
                selectLinkedSubmenu(doc, hasMesh),
                selectLoopsSubmenu(doc, hasMesh),
                selectSimilarSubmenu(doc, hasMesh),
                selectByTraitSubmenu(doc, hasMesh),
                sideOfActiveSubmenu(doc, hasMesh),
                MenuItem.SEPARATOR,
                MenuItem("Select Random (50%)", enabled = hasMesh) {
                    val seed = (System.nanoTime() and 0x7FFF_FFFFL).toInt()
                    runOnMeshes(doc, "Select Random") { s, id, dom -> s.edit.selectRandom(id, dom, RANDOM_RATIO, seed) }
                },
                MenuItem("Checker Deselect", enabled = hasMesh) {
                    runOnMeshes(doc, "Checker Deselect") { s, id, dom -> s.edit.selectCheckerDeselect(id, dom) }
                },
                mirrorSubmenu(doc, hasMesh),
            ),
        )
    }

    private fun selectLinkedSubmenu(doc: Ditto3dDocument, en: Boolean): MenuItem = MenuItem(
        label = "Select Linked",
        enabled = en,
        children = listOf(
            MenuItem("Linked (All)", shortcut = "L", enabled = en) {
                runOnMeshes(doc, "Select Linked") { s, id, dom ->
                    val seed = s.edit.getSelectedIndices(id, dom, 1).firstOrNull() ?: 0
                    s.edit.selectLinkedDelimited(id, dom, seed, delimitFlags = 0)
                }
            },
            MenuItem("Linked (UV Seams)", enabled = en) {
                runOnMeshes(doc, "Select Linked (Seam)") { s, id, dom ->
                    val seed = s.edit.getSelectedIndices(id, dom, 1).firstOrNull() ?: 0
                    s.edit.selectLinkedDelimited(id, dom, seed, delimitFlags = DELIMIT_SEAM)
                }
            },
            MenuItem("Linked (Sharp Edges)", enabled = en) {
                runOnMeshes(doc, "Select Linked (Sharp)") { s, id, dom ->
                    val seed = s.edit.getSelectedIndices(id, dom, 1).firstOrNull() ?: 0
                    s.edit.selectLinkedDelimited(id, dom, seed, delimitFlags = DELIMIT_SHARP)
                }
            },
            MenuItem("Linked (Material)", enabled = en) {
                runOnMeshes(doc, "Select Linked (Material)") { s, id, dom ->
                    val seed = s.edit.getSelectedIndices(id, dom, 1).firstOrNull() ?: 0
                    s.edit.selectLinkedDelimited(id, dom, seed, delimitFlags = DELIMIT_MATERIAL)
                }
            },
            MenuItem.SEPARATOR,
            MenuItem("Linked Flat Faces", enabled = en) {
                runOnMeshes(doc, "Select Linked Flat Faces") { s, id, _ ->
                    val seed = s.edit.getSelectedIndices(id, SelectionDomain.Face, 1).firstOrNull() ?: 0
                    s.edit.selectLinkedFlatFaces(id, seed, FLAT_ANGLE_10_RAD, coplanarOnly = false)
                }
            },
        ),
    )

    private fun selectLoopsSubmenu(doc: Ditto3dDocument, en: Boolean): MenuItem = MenuItem(
        label = "Select Loops",
        enabled = en,
        children = listOf(
            MenuItem("Edge Loops", enabled = en) {
                runOnMeshes(doc, "Select Edge Loops") { s, id, _ ->
                    val seed = s.edit.getSelectedIndices(id, SelectionDomain.Edge, 1).firstOrNull() ?: 0
                    s.edit.selectEdgeLoop(id, seed)
                }
            },
            MenuItem("Edge Rings", enabled = en) {
                runOnMeshes(doc, "Select Edge Rings") { s, id, _ ->
                    val seed = s.edit.getSelectedIndices(id, SelectionDomain.Edge, 1).firstOrNull() ?: 0
                    s.edit.selectEdgeRingNth(id, seed)
                }
            },
            MenuItem.SEPARATOR,
            MenuItem("Select Boundary Loop", enabled = en) {
                runOnMeshes(doc, "Select Boundary Loop") { s, id, _ -> s.edit.selectRegionBoundaryLoop(id) }
            },
            MenuItem("Select Loop Inner-Region", enabled = en) {
                runOnMeshes(doc, "Select Loop Inner-Region") { s, id, _ -> s.edit.selectLoopInnerRegion(id, pickSmaller = true) }
            },
        ),
    )

    private fun selectSimilarSubmenu(doc: Ditto3dDocument, en: Boolean): MenuItem {
        val items = when (doc.state.editContext) {
            EditContext.Vertex -> listOf(
                "Normal" to SIMILAR_VERT_NORMAL,
                "Amount of Adjacent Faces" to SIMILAR_VERT_FACES,
                "Amount of Connecting Edges" to SIMILAR_VERT_VALENCE,
            )
            EditContext.Edge -> listOf(
                "Length" to SIMILAR_EDGE_LEN,
                "Direction" to SIMILAR_EDGE_DIR,
                "Amount of Faces Around an Edge" to SIMILAR_EDGE_FACES,
                "Seam" to SIMILAR_EDGE_SEAM,
                "Sharpness" to SIMILAR_EDGE_SHARP,
            )
            else -> listOf(
                "Normal" to SIMILAR_FACE_NORMAL,
                "Area" to SIMILAR_FACE_AREA,
                "Perimeter" to SIMILAR_FACE_PERIM,
                "Polygon Sides" to SIMILAR_FACE_SIDES,
                "Coplanar" to SIMILAR_FACE_COPLANAR,
                "Material" to SIMILAR_FACE_MATERIAL,
                "Face Group" to SIMILAR_FACE_SET,
            )
        }
        return MenuItem(
            label = "Select Similar",
            enabled = en,
            children = items.map { (name, kind) ->
                MenuItem(name, enabled = en) {
                    runOnMeshes(doc, "Select Similar ($name)") { s, id, dom -> s.edit.selectSimilar(id, dom, kind) }
                }
            },
        )
    }

    private fun selectByTraitSubmenu(doc: Ditto3dDocument, en: Boolean): MenuItem = MenuItem(
        label = "Select All by Trait",
        enabled = en,
        children = listOf(
            MenuItem("Non-Manifold", enabled = en) {
                runOnMeshes(doc, "Select Non-Manifold") { s, id, _ -> s.edit.selectByTrait(id, TRAIT_NON_MANIFOLD) }
            },
            MenuItem("Boundary Edges", enabled = en) {
                runOnMeshes(doc, "Select Boundary Edges") { s, id, _ -> s.edit.selectBoundaryEdges(id) }
            },
            MenuItem("Loose Geometry", enabled = en) {
                runOnMeshes(doc, "Select Loose") { s, id, _ -> s.edit.selectByTrait(id, TRAIT_LOOSE) }
            },
            MenuItem("Interior Faces", enabled = en) {
                runOnMeshes(doc, "Select Interior Faces") { s, id, _ -> s.edit.selectByTrait(id, TRAIT_INTERIOR) }
            },
            MenuItem("Sharp Edges (30°)", enabled = en) {
                runOnMeshes(doc, "Select Sharp Edges") { s, id, _ -> s.edit.selectByTrait(id, TRAIT_SHARP_EDGES, SHARP_ANGLE_30_RAD) }
            },
            MenuItem("UV Seams", enabled = en) {
                runOnMeshes(doc, "Select UV Seams") { s, id, _ -> s.edit.selectByTrait(id, TRAIT_SEAM_EDGES) }
            },
            MenuItem("Poles (5+ Edges)", enabled = en) {
                runOnMeshes(doc, "Select Poles") { s, id, _ -> s.edit.selectByTrait(id, TRAIT_POLES, POLE_MIN_EDGES) }
            },
            MenuItem("Boundary Rim", enabled = en) {
                runOnMeshes(doc, "Select Boundary Rim") { s, id, _ -> s.edit.selectByTrait(id, TRAIT_BOUNDARY_RIM) }
            },
            MenuItem.SEPARATOR,
            MenuItem("Triangles (3)", enabled = en) {
                runOnMeshes(doc, "Select Triangles") { s, id, _ -> s.edit.selectFacesBySides(id, TRI_SIDES, TRI_SIDES) }
            },
            MenuItem("Quads (4)", enabled = en) {
                runOnMeshes(doc, "Select Quads") { s, id, _ -> s.edit.selectFacesBySides(id, QUAD_SIDES, QUAD_SIDES) }
            },
            MenuItem("N-gons (5+)", enabled = en) {
                runOnMeshes(doc, "Select N-gons") { s, id, _ -> s.edit.selectFacesBySides(id, NGON_MIN, NGON_MAX) }
            },
        ),
    )

    private fun sideOfActiveSubmenu(doc: Ditto3dDocument, en: Boolean): MenuItem = MenuItem(
        label = "Side of Active",
        enabled = en,
        children = listOf(
            Triple("+X Side", 0, true),
            Triple("-X Side", 0, false),
            Triple("+Y Side", 1, true),
            Triple("-Y Side", 1, false),
            Triple("+Z Side", 2, true),
            Triple("-Z Side", 2, false),
        ).map { (label, axis, pos) ->
            MenuItem(label, enabled = en) {
                runOnMeshes(doc, "Select $label") { s, id, dom ->
                    val seed = s.edit.getSelectedIndices(id, dom, 1).firstOrNull() ?: 0
                    s.edit.selectSideOfActive(id, dom, seed, axis, positiveSide = pos)
                }
            }
        },
    )

    private fun mirrorSubmenu(doc: Ditto3dDocument, en: Boolean): MenuItem = MenuItem(
        label = "Mirror Selection",
        enabled = en,
        children = listOf("X Axis" to 0, "Y Axis" to 1, "Z Axis" to 2).map { (name, axis) ->
            MenuItem(name, enabled = en) {
                runOnMeshes(doc, "Select Mirror $name") { s, id, dom -> s.edit.selectMirror(id, dom, axis = axis) }
            }
        },
    )
}
