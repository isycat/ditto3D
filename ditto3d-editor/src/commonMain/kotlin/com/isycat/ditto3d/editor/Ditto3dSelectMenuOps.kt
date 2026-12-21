package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch
import toolkit.ui.MenuItem
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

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
 * Full Edit-mode `Select` menu and multi-mesh selection runner backed by `dittomesh::selection`.
 */
internal object Ditto3dSelectMenuOps {
    private fun runOnMeshes(
        doc: Ditto3dDocument,
        label: String,
        requiredDomain: SelectionDomain? = null,
        op: suspend (SceneInput, Long, SelectionDomain) -> Unit,
    ) {
        val domain = doc.state.activeFeatureDomain ?: return
        if (requiredDomain != null && domain != requiredDomain) return
        val ids = doc.state.selectedMeshIds
        if (ids.isEmpty()) return
        doc.context.scope.launch {
            if (doc.state.activeFeatureDomain != domain) return@launch
            with(doc.input) {
                for (id in doc.state.selectedMeshIds) {
                    doc.primitives.setMode(id, MeshMode.Edit)
                    op(this, id, domain)
                }
            }
            doc.enforceKernelSelectionInvariant()
            doc.announce(label)
            doc.requestRender()
        }
    }

    fun selectNoneInContext(doc: Ditto3dDocument) {
        if (doc.state.activeFeatureDomain != null) {
            runOnMeshes(doc, Labels.inputSelectNone()) { s, id, dom -> s.clearSelection(id, dom) }
        } else {
            doc.state = doc.state.withSelection(emptySet())
            doc.requestRender()
        }
    }

    fun buildSelectMenu(doc: Ditto3dDocument): MenuItem {
        val hasAny = doc.state.order.isNotEmpty()
        val activeDomain = doc.state.activeFeatureDomain
        val hasSubMesh = doc.state.selectedMeshIds.isNotEmpty() && activeDomain != null
        return MenuItem(
            label = Labels.toolSelect(),
            icon = Ditto3dActionIcons.selectTool,
            enabled = hasAny,
            children = listOf(
                MenuItem(Labels.inputAll(), shortcut = "Ctrl+A", enabled = hasAny) { doc.actions.selectAllInContext() },
                MenuItem(Labels.inputNone(), shortcut = "Alt+A", enabled = hasAny) { selectNoneInContext(doc) },
                MenuItem(Labels.inputInvert(), shortcut = "Ctrl+I", enabled = hasSubMesh) { doc.actions.invertSelection() },
                MenuItem.SEPARATOR,
                MenuItem(Labels.inputMore(), shortcut = "Ctrl++", enabled = hasSubMesh) { doc.actions.growSelection() },
                MenuItem(Labels.inputLess(), shortcut = "Ctrl+-", enabled = hasSubMesh) { doc.actions.shrinkSelection() },
                MenuItem.SEPARATOR,
                selectLinkedSubmenu(doc, hasSubMesh, activeDomain),
                selectLoopsSubmenu(doc, hasSubMesh, activeDomain),
                selectSimilarSubmenu(doc, hasSubMesh, activeDomain),
                selectByTraitSubmenu(doc, hasSubMesh, activeDomain),
                sideOfActiveSubmenu(doc, hasSubMesh),
                MenuItem.SEPARATOR,
                MenuItem(Labels.inputRandom(), enabled = hasSubMesh) {
                    val seed = kotlin.random.Random.nextInt(Int.MAX_VALUE)
                    runOnMeshes(doc, Labels.inputRandom()) { s, id, dom -> s.selectRandom(id, dom, RANDOM_RATIO, seed) }
                },
                MenuItem(Labels.meshCheckerDeselect(), enabled = hasSubMesh) {
                    runOnMeshes(doc, Labels.meshCheckerDeselect()) { s, id, dom -> s.selectCheckerDeselect(id, dom) }
                },
                mirrorSubmenu(doc, hasSubMesh),
            ),
        )
    }

    private fun selectLinkedSubmenu(doc: Ditto3dDocument, en: Boolean, activeDomain: SelectionDomain?): MenuItem {
        val faceEn = en && activeDomain == SelectionDomain.Face
        return MenuItem(
            label = Labels.inputLinked(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.inputLinkedAll(), shortcut = "L", enabled = en) {
                    runOnMeshes(doc, Labels.inputLinked()) { s, id, dom ->
                        val seed = s.firstSelected(id, dom)
                        s.selectLinkedDelimited(id, dom, seed, delimitFlags = 0)
                    }
                },
                MenuItem(Labels.inputLinkedUv(), enabled = en) {
                    runOnMeshes(doc, Labels.inputLinkedUv()) { s, id, dom ->
                        val seed = s.firstSelected(id, dom)
                        s.selectLinkedDelimited(id, dom, seed, delimitFlags = DELIMIT_SEAM)
                    }
                },
                MenuItem(Labels.inputLinkedEdges(), enabled = en) {
                    runOnMeshes(doc, Labels.inputLinkedEdges()) { s, id, dom ->
                        val seed = s.firstSelected(id, dom)
                        s.selectLinkedDelimited(id, dom, seed, delimitFlags = DELIMIT_SHARP)
                    }
                },
                MenuItem(Labels.inputLinkedMaterial(), enabled = en) {
                    runOnMeshes(doc, Labels.inputLinkedMaterial()) { s, id, dom ->
                        val seed = s.firstSelected(id, dom)
                        s.selectLinkedDelimited(id, dom, seed, delimitFlags = DELIMIT_MATERIAL)
                    }
                },
                MenuItem.SEPARATOR,
                MenuItem(Labels.inputLinkedFlat(), enabled = faceEn) {
                    runOnMeshes(doc, Labels.inputLinkedFlat(), SelectionDomain.Face) { s, id, _ ->
                        val seed = s.firstSelected(id, SelectionDomain.Face)
                        s.selectLinkedFlatFaces(id, seed, FLAT_ANGLE_10_RAD, coplanarOnly = false)
                    }
                },
            ),
        )
    }

    private fun selectLoopsSubmenu(doc: Ditto3dDocument, en: Boolean, activeDomain: SelectionDomain?): MenuItem {
        val edgeEn = en && activeDomain == SelectionDomain.Edge
        val faceEn = en && activeDomain == SelectionDomain.Face
        return MenuItem(
            label = Labels.inputLoops(),
            enabled = edgeEn || faceEn,
            children = listOf(
                MenuItem(Labels.inputEdgeLoops(), enabled = edgeEn) {
                    runOnMeshes(doc, Labels.inputEdgeLoops(), SelectionDomain.Edge) { s, id, _ ->
                        val seed = s.firstSelected(id, SelectionDomain.Edge)
                        s.selectEdgeLoop(id, seed)
                    }
                },
                MenuItem(Labels.inputEdgeRings(), enabled = edgeEn) {
                    runOnMeshes(doc, Labels.inputEdgeRings(), SelectionDomain.Edge) { s, id, _ ->
                        val seed = s.firstSelected(id, SelectionDomain.Edge)
                        s.selectEdgeRingNth(id, seed)
                    }
                },
                MenuItem.SEPARATOR,
                MenuItem(Labels.inputBoundaryLoop(), enabled = edgeEn) {
                    runOnMeshes(doc, Labels.inputBoundaryLoop(), SelectionDomain.Edge) { s, id, _ -> s.selectRegionBoundaryLoop(id) }
                },
                MenuItem(Labels.inputInner(), enabled = faceEn) {
                    runOnMeshes(doc, Labels.inputInner(), SelectionDomain.Face) { s, id, _ ->
                        s.selectLoopInnerRegion(id, pickSmaller = true)
                    }
                },
            ),
        )
    }

    private fun selectSimilarSubmenu(doc: Ditto3dDocument, en: Boolean, activeDomain: SelectionDomain?): MenuItem {
        val items = when (activeDomain) {
            SelectionDomain.Vertex -> listOf(
                Labels.inputNormal() to SIMILAR_VERT_NORMAL,
                Labels.inputAdjacent() to SIMILAR_VERT_FACES,
                Labels.inputConnecting() to SIMILAR_VERT_VALENCE,
            )
            SelectionDomain.Edge -> listOf(
                Labels.inputLength() to SIMILAR_EDGE_LEN,
                Labels.inputDirection() to SIMILAR_EDGE_DIR,
                Labels.inputAround() to SIMILAR_EDGE_FACES,
                Labels.inputSeam() to SIMILAR_EDGE_SEAM,
                Labels.inputSharpness() to SIMILAR_EDGE_SHARP,
            )
            SelectionDomain.Face -> listOf(
                Labels.inputNormal() to SIMILAR_FACE_NORMAL,
                Labels.inputArea() to SIMILAR_FACE_AREA,
                Labels.inputPerimeter() to SIMILAR_FACE_PERIM,
                Labels.inputSides() to SIMILAR_FACE_SIDES,
                Labels.inputCoplanar() to SIMILAR_FACE_COPLANAR,
                Labels.inputMaterial() to SIMILAR_FACE_MATERIAL,
                Labels.inputGroup() to SIMILAR_FACE_SET,
            )
            null -> emptyList()
        }
        return MenuItem(
            label = Labels.inputSimilar(),
            enabled = en && items.isNotEmpty(),
            children = items.map { (name, kind) ->
                MenuItem(name, enabled = en) {
                    runOnMeshes(doc, Labels.inputSimilarLabel(name), activeDomain) { s, id, dom -> s.selectSimilar(id, dom, kind) }
                }
            },
        )
    }

    private fun selectByTraitSubmenu(doc: Ditto3dDocument, en: Boolean, activeDomain: SelectionDomain?): MenuItem {
        val vertEn = en && activeDomain == SelectionDomain.Vertex
        val edgeEn = en && activeDomain == SelectionDomain.Edge
        val faceEn = en && activeDomain == SelectionDomain.Face
        return MenuItem(
            label = Labels.inputTrait(),
            enabled = en,
            children = listOf(
                MenuItem(Labels.inputNonManifold(), enabled = edgeEn) {
                    runOnMeshes(doc, Labels.inputNonManifold(), SelectionDomain.Edge) { s, id, _ ->
                        s.selectByTrait(id, TRAIT_NON_MANIFOLD)
                    }
                },
                MenuItem(Labels.inputBoundary(), enabled = edgeEn) {
                    runOnMeshes(doc, Labels.inputBoundary(), SelectionDomain.Edge) { s, id, _ -> s.selectBoundaryEdges(id) }
                },
                MenuItem(Labels.inputLoose(), enabled = vertEn) {
                    runOnMeshes(doc, Labels.inputLoose(), SelectionDomain.Vertex) { s, id, _ -> s.selectByTrait(id, TRAIT_LOOSE) }
                },
                MenuItem(Labels.inputInterior(), enabled = faceEn) {
                    runOnMeshes(doc, Labels.inputInterior(), SelectionDomain.Face) { s, id, _ -> s.selectByTrait(id, TRAIT_INTERIOR) }
                },
                MenuItem(Labels.inputSharp(), enabled = edgeEn) {
                    runOnMeshes(doc, Labels.inputSharp(), SelectionDomain.Edge) { s, id, _ ->
                        s.selectByTrait(id, TRAIT_SHARP_EDGES, SHARP_ANGLE_30_RAD)
                    }
                },
                MenuItem(Labels.inputSeams(), enabled = edgeEn) {
                    runOnMeshes(doc, Labels.inputSeams(), SelectionDomain.Edge) { s, id, _ -> s.selectByTrait(id, TRAIT_SEAM_EDGES) }
                },
                MenuItem(Labels.inputPoles(), enabled = vertEn) {
                    runOnMeshes(doc, Labels.inputPoles(), SelectionDomain.Vertex) { s, id, _ ->
                        s.selectByTrait(id, TRAIT_POLES, POLE_MIN_EDGES)
                    }
                },
                MenuItem(Labels.inputRim(), enabled = edgeEn) {
                    runOnMeshes(doc, Labels.inputRim(), SelectionDomain.Edge) { s, id, _ -> s.selectByTrait(id, TRAIT_BOUNDARY_RIM) }
                },
                MenuItem.SEPARATOR,
                MenuItem(Labels.inputTriangles(), enabled = faceEn) {
                    runOnMeshes(doc, Labels.inputTriangles(), SelectionDomain.Face) { s, id, _ ->
                        s.selectFacesBySides(id, TRI_SIDES, TRI_SIDES)
                    }
                },
                MenuItem(Labels.inputQuads(), enabled = faceEn) {
                    runOnMeshes(doc, Labels.inputQuads(), SelectionDomain.Face) { s, id, _ ->
                        s.selectFacesBySides(id, QUAD_SIDES, QUAD_SIDES)
                    }
                },
                MenuItem(Labels.inputNgons(), enabled = faceEn) {
                    runOnMeshes(doc, Labels.inputNgons(), SelectionDomain.Face) { s, id, _ ->
                        s.selectFacesBySides(id, NGON_MIN, NGON_MAX)
                    }
                },
            ),
        )
    }

    private fun sideOfActiveSubmenu(doc: Ditto3dDocument, en: Boolean): MenuItem = MenuItem(
        label = Labels.inputSide(),
        enabled = en,
        children = listOf(
            Triple(Labels.inputSideLabel("+X"), 0, true),
            Triple(Labels.inputSideLabel("-X"), 0, false),
            Triple(Labels.inputSideLabel("+Y"), 1, true),
            Triple(Labels.inputSideLabel("-Y"), 1, false),
            Triple(Labels.inputSideLabel("+Z"), 2, true),
            Triple(Labels.inputSideLabel("-Z"), 2, false),
        ).map { (label, axis, pos) ->
            MenuItem(label, enabled = en) {
                runOnMeshes(doc, Labels.inputSelectLabel(label)) { s, id, dom ->
                    val seed = s.firstSelected(id, dom)
                    s.selectSideOfActive(id, dom, seed, axis, positiveSide = pos)
                }
            }
        },
    )

    private fun mirrorSubmenu(doc: Ditto3dDocument, en: Boolean): MenuItem = MenuItem(
        label = Labels.inputMirror(),
        enabled = en,
        children = listOf("X", "Y", "Z").mapIndexed { axis, letter ->
            val name = Labels.inputAxisLabel(letter)
            MenuItem(name, enabled = en) {
                runOnMeshes(doc, Labels.inputMirrorLabel(name)) { s, id, dom -> s.selectMirror(id, dom, axis = axis) }
            }
        },
    )
}
