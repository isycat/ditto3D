package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.kernel.BisectPlaneSpec
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
import com.isycat.ditto3d.i18n.Ditto3dStrings as Labels

private const val DEFAULT_QUAD_SIDES = 4
private const val NGON_MIN_SIDES = 5
private const val NGON_MAX_SIDES = 64
private const val TRI_SIDES = 3

internal object Ditto3dRound2Actions {
    fun runEditOp(doc: Ditto3dDocument, op: String) {
        when (op) {
            "loop-cut" -> doc.actions.runMeshCleanOp(Labels.meshLoopCut()) { s, id -> s.loopCutMulti(id, startEdge = -1, cuts = 1) }
            "edge-slide" -> doc.actions.runMeshCleanOp(Labels.meshEdgeSlide()) { s, id -> s.edgeSlide(id, factor = 0.25f) }
            "offset-loop" -> doc.actions.runMeshCleanOp(Labels.meshOffsetEdgeLoop()) { s, id -> s.offsetEdgeLoopSlide(id, factor = 0.2f) }
            "rip" -> doc.actions.runMeshCleanOp(Labels.meshRipVertices()) { s, id -> s.ripSelectedVertices(id) }
            "bisect" -> {
                val c = doc.state.activeObject()?.bounds?.center
                doc.actions.runMeshCleanOp(Labels.meshBisect()) { s, id ->
                    s.bisectPlane(id, BisectPlaneSpec(c?.x ?: 0f, c?.y ?: 0f, c?.z ?: 0f, 1f, 0f, 0f))
                }
            }
            "bevel-smooth" -> doc.actions.runMeshCleanOp(Labels.meshSmoothBevel()) { s, id ->
                s.bevelEdgesProfile(id, width = 0.08f, segments = 3, profile = 0.5f)
            }
            "sel-ring" -> doc.actions.runExtendedSelectOp(Labels.meshSelectEdgeRing(), SelectionDomain.Edge) { s, id, _ ->
                s.selectEdgeRing(id, startEdge = -1)
            }
            "sel-coplanar" -> doc.actions.runExtendedSelectOp(Labels.meshSelectCoplanar(), SelectionDomain.Face) { s, id, _ ->
                s.selectCoplanarFaces(id, seedFace = -1)
            }
            "sel-tris" -> doc.actions.runExtendedSelectOp(Labels.meshSelectTriangles(), SelectionDomain.Face) { s, id, _ ->
                s.selectFacesBySides(id, TRI_SIDES, TRI_SIDES)
            }
            "sel-quads" -> doc.actions.runExtendedSelectOp(Labels.meshSelectQuads(), SelectionDomain.Face) { s, id, _ ->
                s.selectFacesBySides(id, DEFAULT_QUAD_SIDES, DEFAULT_QUAD_SIDES)
            }
            "sel-ngons" -> doc.actions.runExtendedSelectOp(Labels.meshSelectNGons(), SelectionDomain.Face) { s, id, _ ->
                s.selectFacesBySides(id, NGON_MIN_SIDES, NGON_MAX_SIDES)
            }
            "uv-follow-quads" -> doc.studio.runExtendedUvOp(Labels.uvFollowQuads()) { s, id ->
                s.followActiveQuads(id)
            }
        }
    }

    fun extractMaskToMesh(doc: Ditto3dDocument) {
        val srcId = doc.state.activeObjectId ?: return
        val srcName = doc.state.activeObject()?.name ?: Labels.actionMenuMesh()
        doc.context.scope.launch {
            val newId = doc.maskExtract(srcId)
            if (newId <= 0L) return@launch
            val extracted = doc.primitives.objectInfo(newId, Labels.meshExtractedMask(srcName))
            doc.undo.perform(
                object : Edit {
                    override val name: String = Labels.sculptMaskExtract()
                    override fun apply() {
                        doc.state = doc.state.withAddedObject(extracted, select = true)
                        doc.requestRender()
                    }

                    override fun revert() {
                        doc.state = doc.state.withRemovedObject(extracted.id)
                        doc.requestRender()
                    }
                },
            )
            doc.announce(Labels.sculptMaskExtract())
        }
    }

    fun setPaintLayerChannel(doc: Ditto3dDocument, layerId: Int, channelId: Int, enabled: Boolean) {
        doc.paint.setPaintLayerChannel(layerId, channelId, enabled)
    }

    fun exportPbrExr(doc: Ditto3dDocument) {
        Ditto3dSubstanceParity.exportWithPreset(doc, PbrExportPreset.OpenExr16)
    }
}
