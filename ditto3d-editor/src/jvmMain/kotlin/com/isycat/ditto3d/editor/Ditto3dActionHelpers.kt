package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MeshSummary
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoMeshNative
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.EditOverlayView
import com.isycat.ditto3d.kernel.ZeroCopyRenderView
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.RenderMeshInput
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val LONG_BYTES = 8L
private const val INT_BYTES = 4L
private const val EDGE_PAIR_BYTES = 8L
private const val TRI_STRIDE_BYTES = 12L
private const val WORD_SHIFT = 6
private const val WORD_MASK = 63

internal data class SyncedRenderInputs(val meshes: List<RenderMeshInput>, val subCounts: SubSelectionCounts, val subCentroid: Vec3?)

internal fun shouldElevateSelected(snap: SceneDocumentState): Boolean = snap.macroMode == MacroMode.Model &&
    (snap.toolMode == ModelToolMode.Sculpt || snap.toolMode == ModelToolMode.Paint) &&
    snap.selectedIds.isNotEmpty()

internal fun syncRenderMeshInputs(
    scene: DittoScene,
    snapshotState: SceneDocumentState,
    texMap: Map<Long, List<PbrTextureSet>>,
    inSubEdit: Boolean,
): SyncedRenderInputs {
    val needOverlay = snapshotState.viewportPrefs.showWireframeOverlay ||
        snapshotState.viewportPrefs.shading == ShadingMode.Wireframe ||
        inSubEdit
    var subCounts = SubSelectionCounts()
    var subCentroid: Vec3? = null
    val inputs = snapshotState.order.mapNotNull { id ->
        val info = snapshotState.objectById(id) ?: return@mapNotNull null
        if (!info.visible) return@mapNotNull null
        val srv = scene.surface.syncSurfaceRenderView(id)
        val ov = if (needOverlay) scene.views.syncEditOverlay(id) else null
        val topoRv = if (needOverlay) scene.views.syncRenderView(id) else null
        val t2f = if (inSubEdit) scene.surface.triToFace(id) else null
        if (inSubEdit && ov != null && id == snapshotState.activeObjectId) {
            subCounts = countSubSelection(ov)
            if (topoRv != null) {
                subCentroid = computeSubSelectionCentroid(snapshotState.editContext, ov, topoRv, t2f?.triToFace, t2f?.count ?: 0)
            }
        }
        RenderMeshInput(
            id = id,
            surfaceView = srv,
            overlayView = ov,
            overlayRenderView = topoRv,
            triToFace = t2f?.triToFace,
            triToFaceCount = t2f?.count ?: 0,
            selected = id in snapshotState.selectedIds,
            materialTextures = texMap[id].orEmpty(),
        )
    }
    return SyncedRenderInputs(inputs, subCounts, subCentroid)
}

internal fun computeSubSelectionCentroid(
    ctx: EditContext,
    ov: EditOverlayView,
    rv: ZeroCopyRenderView,
    triToFace: MemorySegment?,
    triToFaceCount: Int,
): Vec3? = when (ctx) {
    EditContext.Vertex -> selectedVertexCentroid(ov, rv)
    EditContext.Edge -> selectedEdgeCentroid(ov, rv)
    EditContext.Face -> selectedFaceCentroid(ov, rv, triToFace, triToFaceCount)
    else -> null
}

private fun selectedVertexCentroid(ov: EditOverlayView, rv: ZeroCopyRenderView): Vec3? {
    val words = ov.selection.vertSelectWords
    val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
    val seg = rv.moonshineVertices
    var sx = 0.0
    var sy = 0.0
    var sz = 0.0
    var count = 0
    for (wIdx in 0 until ov.selection.vertSelectWordCount) {
        var bits = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
        while (bits != 0L) {
            val v = wIdx * Long.SIZE_BITS + java.lang.Long.numberOfTrailingZeros(bits)
            if (v in 0 until rv.vertexCount) {
                val off = v.toLong() * stride
                sx += seg.get(ValueLayout.JAVA_FLOAT, off)
                sy += seg.get(ValueLayout.JAVA_FLOAT, off + INT_BYTES)
                sz += seg.get(ValueLayout.JAVA_FLOAT, off + INT_BYTES * 2L)
                count++
            }
            bits = bits and (bits - 1L)
        }
    }
    return if (count > 0) Vec3((sx / count).toFloat(), (sy / count).toFloat(), (sz / count).toFloat()) else null
}

private fun selectedEdgeCentroid(ov: EditOverlayView, rv: ZeroCopyRenderView): Vec3? {
    val pairs = ov.edges.edgePairs
    val flags = ov.edges.edgeFlags
    val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
    val seg = rv.moonshineVertices
    var sx = 0.0
    var sy = 0.0
    var sz = 0.0
    var count = 0
    for (e in 0 until ov.edges.edgeCount) {
        if ((flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt() and EditOverlayView.EDGE_SELECTED_BIT) == 0) continue
        val base = e.toLong() * EDGE_PAIR_BYTES
        val a = pairs.get(ValueLayout.JAVA_INT, base)
        val b = pairs.get(ValueLayout.JAVA_INT, base + INT_BYTES)
        if (a in 0 until rv.vertexCount && b in 0 until rv.vertexCount) {
            val oa = a.toLong() * stride
            val ob = b.toLong() * stride
            sx += seg.get(ValueLayout.JAVA_FLOAT, oa) + seg.get(ValueLayout.JAVA_FLOAT, ob)
            sy += seg.get(ValueLayout.JAVA_FLOAT, oa + INT_BYTES) + seg.get(ValueLayout.JAVA_FLOAT, ob + INT_BYTES)
            sz += seg.get(ValueLayout.JAVA_FLOAT, oa + INT_BYTES * 2L) + seg.get(ValueLayout.JAVA_FLOAT, ob + INT_BYTES * 2L)
            count += 2
        }
    }
    return if (count > 0) Vec3((sx / count).toFloat(), (sy / count).toFloat(), (sz / count).toFloat()) else null
}

private fun selectedFaceCentroid(ov: EditOverlayView, rv: ZeroCopyRenderView, triToFace: MemorySegment?, triToFaceCount: Int): Vec3? {
    val words = ov.selection.faceSelectWords
    val wordCount = ov.selection.faceSelectWordCount
    if (wordCount <= 0) return null
    val tris = rv.triIndices
    val stride = DittoMeshNative.MOONSHINE_VERTEX_BYTES
    val seg = rv.moonshineVertices
    var sx = 0.0
    var sy = 0.0
    var sz = 0.0
    var count = 0
    for (t in 0 until rv.triCount) {
        val faceIdx = if (triToFace != null && t < triToFaceCount) {
            triToFace.get(ValueLayout.JAVA_INT, t.toLong() * INT_BYTES)
        } else {
            t
        }
        val wIdx = faceIdx ushr WORD_SHIFT
        if (wIdx !in 0 until wordCount) continue
        val word = words.get(ValueLayout.JAVA_LONG, wIdx.toLong() * LONG_BYTES)
        if ((word and (1L shl (faceIdx and WORD_MASK))) == 0L) continue
        val base = t.toLong() * TRI_STRIDE_BYTES
        for (k in 0..2) {
            val v = tris.get(ValueLayout.JAVA_INT, base + k.toLong() * INT_BYTES)
            if (v in 0 until rv.vertexCount) {
                val off = v.toLong() * stride
                sx += seg.get(ValueLayout.JAVA_FLOAT, off)
                sy += seg.get(ValueLayout.JAVA_FLOAT, off + INT_BYTES)
                sz += seg.get(ValueLayout.JAVA_FLOAT, off + INT_BYTES * 2L)
                count++
            }
        }
    }
    return if (count > 0) Vec3((sx / count).toFloat(), (sy / count).toFloat(), (sz / count).toFloat()) else null
}

internal fun countSubSelection(ov: EditOverlayView): SubSelectionCounts {
    val verts = countBitSet(ov.selection.vertSelectWords, ov.selection.vertSelectWordCount)
    val faces = countBitSet(ov.selection.faceSelectWords, ov.selection.faceSelectWordCount)
    var edges = 0
    val flags = ov.edges.edgeFlags
    for (e in 0 until ov.edges.edgeCount) {
        if ((flags.get(ValueLayout.JAVA_BYTE, e.toLong()).toInt() and EditOverlayView.EDGE_SELECTED_BIT) != 0) edges++
    }
    return SubSelectionCounts(vertices = verts, edges = edges, faces = faces)
}

private fun countBitSet(words: MemorySegment, wordCount: Int): Int {
    var total = 0
    for (i in 0 until wordCount) {
        total += java.lang.Long.bitCount(words.get(ValueLayout.JAVA_LONG, i.toLong() * LONG_BYTES))
    }
    return total
}

internal fun Ditto3dDocument.attachMeshTexture(meshId: Long, tex: PbrTextureSet) {
    val existing = texturesByMesh[meshId]
    val alreadyAttached = existing != null && existing.size == 1 && existing[0] === tex &&
        directMeshInputs.any { it.id == meshId && it.materialTextures.size == 1 && it.materialTextures[0] === tex }
    if (!alreadyAttached) {
        val list = listOf(tex)
        texturesByMesh = texturesByMesh + (meshId to list)
        textureRevision++
        val cur = directMeshInputs
        if (cur.isNotEmpty()) {
            directMeshInputs = cur.map { input ->
                if (input.id == meshId) input.copy(materialTextures = list) else input
            }
        }
    }
    requestFastRender()
}

internal fun Ditto3dDocumentActions.recordKernelUndo(label: String, id: Long) {
    doc.undo.record(
        object : Edit {
            override val name: String = label
            override fun apply() {
                doc.context.scope.launch {
                    val next = doc.actor.runOnKernel { scene ->
                        scene.history.redo(id)
                        doc.actor.summarizeSync(scene, id)
                    }
                    applySummary(id, "Redo $label", next, announceOp = true)
                }
            }

            override fun revert() {
                doc.context.scope.launch {
                    val prev = doc.actor.runOnKernel { scene ->
                        scene.history.undo(id)
                        doc.actor.summarizeSync(scene, id)
                    }
                    applySummary(id, "Undo $label", prev, announceOp = true)
                }
            }
        },
    )
}

internal fun Ditto3dDocumentActions.applySummary(id: Long, label: String, summary: MeshSummary, announceOp: Boolean) {
    doc.state = doc.state.withUpdatedObject(id) {
        it.copy(
            location = summary.bounds.center,
            vertexCount = summary.vertexCount,
            triangleCount = summary.triangleCount,
            edgeCount = summary.edgeCount,
            bounds = summary.bounds,
        )
    }
    if (announceOp) doc.announce(label)
    doc.requestRender()
    doc.studio.refreshUvPreview()
}

fun Ditto3dViewActions.toggleShowFps() {
    doc.state = doc.state.copy(
        viewportPrefs = doc.state.viewportPrefs.copy(showFps = !doc.state.viewportPrefs.showFps),
    )
}
