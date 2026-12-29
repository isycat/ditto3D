package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneUvOperations
import com.isycat.ditto3d.core.UvPreferencesState
import com.isycat.ditto3d.core.UvUnwrapMethod
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.UvSelectionBox
import kotlinx.coroutines.launch
import kotlin.math.PI

internal fun Ditto3dDocument.updateUvPrefs(transform: (UvPreferencesState) -> UvPreferencesState) {
    state = state.copy(uvPrefs = transform(state.uvPrefs))
}

internal fun Ditto3dStudioActions.updateUvPrefs(transform: (UvPreferencesState) -> UvPreferencesState) = doc.updateUvPrefs(transform)

internal fun Ditto3dDocument.syncPaintUdimGrid() {
    val id = state.activeObjectId ?: return
    history.edit(Ditto3dStrings.uvPackUdim(), EditScope(repainted = listOf(id), createsLayers = false)) {
        syncPaintAfterUvChange(id)
        requestRender()
    }
}

internal fun Ditto3dDocument.selectUvIslandAt(u: Float, v: Float, additive: Boolean) {
    val domain = state.activeFeatureDomain ?: return
    selectUvs { id ->
        selectIslandAt(id, domain, u, v, additive)
        enforceKernelSelectionInvariant()
    }
}

internal fun Ditto3dDocument.selectUvBox(minU: Float, minV: Float, maxU: Float, maxV: Float, additive: Boolean) {
    val domain = state.activeFeatureDomain ?: return
    selectUvs { id ->
        selectBox(id, domain, UvSelectionBox(minU, minV, maxU, maxV), if (additive) SelectionOp.Add else SelectionOp.Replace)
        enforceKernelSelectionInvariant()
    }
}

/** The mesh that the UV view changes: the active one, or else the first that is selected. */
internal fun Ditto3dDocument.editedUvMesh(): Long? =
    state.activeObjectId?.takeIf { it in state.selectedIds && state.objectById(it)?.isMesh == true }
        ?: state.selectedMeshIds.firstOrNull()

private fun Ditto3dDocument.selectUvs(select: suspend SceneUvOperations.(Long) -> Unit) {
    val id = editedUvMesh() ?: return
    uvDrag.pause()
    context.scope.launch {
        history.unrecorded {
            primitives.uv.select(id)
            showUvOverlay(id, fast = false)
        }
    }
}

internal suspend fun Ditto3dDocument.showUvOverlay(id: Long, fast: Boolean) {
    val snapshot = platform.readUvOverlay(id)
    if (state.activeObjectId == id || id in state.selectedMeshIds) {
        uvOverlaySnapshot = snapshot
        if (fast) requestFastRender() else requestRender()
    }
}

internal fun Ditto3dDocument.runUvUnwrap(method: UvUnwrapMethod = state.uvPrefs.unwrapMethod) {
    if (state.uvPrefs.unwrapMethod != method) {
        updateUvPrefs { it.copy(unwrapMethod = method) }
    }
    when (method) {
        UvUnwrapMethod.Pelt -> runUvAction("pelt")
        UvUnwrapMethod.MinimumStretch -> runUvAction("unwrap")
        UvUnwrapMethod.AngleBased -> runUvAction("lscm")
        UvUnwrapMethod.SmartProject -> runUvAction("smart")
        UvUnwrapMethod.FollowActiveQuads -> Ditto3dRound2Actions.runEditOp(this, "uv-follow-quads")
        UvUnwrapMethod.Cube -> runUvAction("box")
        UvUnwrapMethod.Cylinder -> runUvAction("cylinder")
        UvUnwrapMethod.Sphere -> runUvAction("sphere")
    }
}

private val NO_PAINT_SYNC_ACTIONS = setOf("mark-seam")

/** Unwrapping more triangles than this along the seams alone takes too long. */
private const val MAX_SEAM_UNWRAP_TRIANGLES = 250_000

/** Lays the mesh flat along the seams it has, with the chosen method if that one follows seams. */
private suspend fun Ditto3dDocument.unwrapAlongSeams(id: Long) {
    val prefs = state.uvPrefs
    val heavy = (state.objectById(id)?.triangleCount ?: 0) > MAX_SEAM_UNWRAP_TRIANGLES
    when {
        heavy -> primitives.smartProject(id, angle = prefs.angleLimitRad, margin = prefs.islandMargin)
        prefs.unwrapMethod == UvUnwrapMethod.Pelt -> unwrapPelt(id)
        prefs.unwrapMethod == UvUnwrapMethod.AngleBased -> unwrapLscm(id)
        else -> unwrapSlim(id)
    }
}

private suspend fun Ditto3dDocument.unwrapPelt(id: Long) = with(state.uvPrefs) {
    primitives.uv.unwrapPelt(id, iterations = relaxIterations, margin = islandMargin, stretcherTension = peltTension)
}

private suspend fun Ditto3dDocument.unwrapSlim(id: Long) = with(state.uvPrefs) {
    primitives.uv.unwrapSlim(id, iterations = relaxIterations, margin = islandMargin)
}

private suspend fun Ditto3dDocument.unwrapLscm(id: Long) = with(state.uvPrefs) {
    primitives.uv.unwrapLscm(id, margin = islandMargin, relaxIters = relaxIterations)
}

private val UvPreferencesState.angleLimitRad: Float get() = (angleLimitDeg * PI / 180.0).toFloat()

internal fun Ditto3dDocument.runUvAction(action: String) {
    val id = state.activeObjectId ?: return
    val prefs = state.uvPrefs
    val label = uvActionLabel(action) ?: return
    history.edit(label, EditScope.meshAndPaint(id)) {
        when (action) {
            "seams" -> {
                primitives.uv.autoSeams(id, angleDeg = prefs.angleLimitDeg)
                unwrapAlongSeams(id)
            }
            "mark-seam" -> markOrClearSelectedSeams(id, seam = true)
            "clear-seam" -> markOrClearSelectedSeams(id, seam = false)
            "pelt" -> unwrapPelt(id)
            "unwrap" -> unwrapSlim(id)
            "lscm" -> unwrapLscm(id)
            "smart" -> primitives.smartProject(id, angle = prefs.angleLimitRad, margin = prefs.islandMargin)
            "box" -> primitives.uv.projectBox(id, scale = 1f)
            "cylinder" -> primitives.uv.projectCylindrical(id)
            "sphere" -> primitives.uv.projectSpherical(id)
            "reset" -> primitives.uv.resetUvs(id)
            "orient" -> primitives.uv.orientSelected(id)
            "avg-scale" -> primitives.uv.averageIslandsScale(id)
            "relax" -> primitives.uv.relaxUvs(id, iterations = prefs.relaxIterations)
            "pack" -> primitives.uv.packUdim(id, tileCount = prefs.udimTiles, margin = prefs.islandMargin)
        }
        if (action !in NO_PAINT_SYNC_ACTIONS) syncPaintAfterUvChange(id)
        enforceKernelSelectionInvariant()
        announce(label)
        refreshUvPreview()
        requestRender()
    }
}

private suspend fun Ditto3dDocument.markOrClearSelectedSeams(id: Long, seam: Boolean) {
    primitives.setMode(id, MeshMode.Edit)
    val convertedFromOther = !hasSelected(id, SelectionDomain.Edge) && convertNonEdgeSelectionToEdges(id)
    primitives.uv.markSelectedSeams(id, seam = seam)
    if (convertedFromOther) {
        primitives.clearSelection(id, SelectionDomain.Edge)
    }
    enforceKernelSelectionInvariant()
}

private suspend fun Ditto3dDocument.convertNonEdgeSelectionToEdges(id: Long): Boolean {
    val source = when {
        hasSelected(id, SelectionDomain.Face) -> SelectionDomain.Face
        hasSelected(id, SelectionDomain.Vertex) -> SelectionDomain.Vertex
        else -> return false
    }
    primitives.convertSelection(id, source, SelectionDomain.Edge)
    return true
}

private suspend fun Ditto3dDocument.hasSelected(meshId: Long, domain: SelectionDomain): Boolean {
    val first = input.firstSelected(meshId, domain)
    return first > 0 || input.isSelected(meshId, domain, 0)
}

private fun uvActionLabel(action: String): String? = when (action) {
    "seams" -> Ditto3dStrings.uvAutoSeams()
    "mark-seam" -> Ditto3dStrings.uvMarkSeam()
    "clear-seam" -> Ditto3dStrings.uvClearSeam()
    "pelt" -> Ditto3dStrings.uvUnwrapPelt()
    "unwrap" -> Ditto3dStrings.uvUnwrapSlim()
    "lscm" -> Ditto3dStrings.uvUnwrapLscm()
    "smart" -> Ditto3dStrings.uvSmartProject()
    "box" -> Ditto3dStrings.uvProjectBox()
    "cylinder" -> Ditto3dStrings.uvProjectCyl()
    "sphere" -> Ditto3dStrings.uvProjectSph()
    "reset" -> Ditto3dStrings.uvReset()
    "orient" -> Ditto3dStrings.uvOrient()
    "avg-scale" -> Ditto3dStrings.uvEqualize()
    "relax" -> Ditto3dStrings.uvRelax()
    "pack" -> Ditto3dStrings.uvPackUdim()
    else -> null
}
