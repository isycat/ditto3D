package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneUvOperations
import com.isycat.ditto3d.core.UvPreferencesState
import com.isycat.ditto3d.core.UvSelectionBox
import com.isycat.ditto3d.core.UvTransformStep
import com.isycat.ditto3d.core.UvUnwrapMethod
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import kotlinx.coroutines.launch
import kotlin.math.PI

internal fun Ditto3dDocument.updateUvPrefs(transform: (UvPreferencesState) -> UvPreferencesState) {
    state = state.copy(uvPrefs = transform(state.uvPrefs))
}

internal fun Ditto3dStudioActions.updateUvPrefs(transform: (UvPreferencesState) -> UvPreferencesState) = doc.updateUvPrefs(transform)

internal fun Ditto3dDocument.syncPaintUdimGrid() {
    val id = state.activeObjectId ?: return
    context.scope.launch {
        syncPaintAfterUvChange(id, saveUndo = false)
        requestRender()
    }
}

internal fun Ditto3dDocument.selectUvIslandAt(u: Float, v: Float, additive: Boolean) {
    val domain = state.activeFeatureDomain ?: return
    updateUvOverlay { id ->
        selectIslandAt(id, u, v, additive)
        convertUvSelectionToActiveDomain(id, domain)
    }
}

internal fun Ditto3dDocument.selectUvBox(minU: Float, minV: Float, maxU: Float, maxV: Float, additive: Boolean) {
    val domain = state.activeFeatureDomain ?: return
    updateUvOverlay { id ->
        selectBox(id, UvSelectionBox(minU, minV, maxU, maxV), if (additive) SelectionOp.Add else SelectionOp.Replace)
        convertUvSelectionToActiveDomain(id, domain)
    }
}

private suspend fun Ditto3dDocument.convertUvSelectionToActiveDomain(id: Long, domain: SelectionDomain) {
    if (domain == SelectionDomain.Edge) {
        primitives.convertSelection(id, SelectionDomain.Face, SelectionDomain.Edge)
    } else if (domain == SelectionDomain.Vertex) {
        primitives.convertSelection(id, SelectionDomain.Face, SelectionDomain.Vertex)
    }
    enforceKernelSelectionInvariant()
}

internal fun Ditto3dDocument.transformSelectedUvs(step: UvTransformStep) = updateUvOverlay { id -> transformSelected(id, step) }

internal fun Ditto3dDocument.runUvSculptDab(spec: UvSculptDabSpec) = updateUvOverlay(fast = true) { id -> sculptDab(id, spec) }

private fun Ditto3dDocument.updateUvOverlay(fast: Boolean = false, change: suspend SceneUvOperations.(Long) -> Unit) {
    val id = state.activeObjectId?.takeIf { it in state.selectedIds && state.objectById(it)?.isMesh == true }
        ?: state.selectedMeshIds.firstOrNull()
        ?: return
    context.scope.launch {
        primitives.uv.change(id)
        val snapshot = platform.readUvOverlay(id)
        if (state.activeObjectId == id || id in state.selectedMeshIds) {
            uvOverlaySnapshot = snapshot
            if (fast) requestFastRender() else requestRender()
        }
    }
}

internal fun Ditto3dDocument.finishUvTransform() {
    val id = state.activeObjectId ?: return
    context.scope.launch {
        val syncedPaint = syncPaintAfterUvChange(id)
        recordGeometryEdit(id, Ditto3dStrings.uvTransform(), coupledPaint = syncedPaint)
        refreshUvPreview()
        requestRender()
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

private val NO_PAINT_SYNC_ACTIONS = setOf("seams", "mark-seam")

internal fun Ditto3dDocument.runUvAction(action: String) {
    val id = state.activeObjectId ?: return
    val prefs = state.uvPrefs
    val angleRad = (prefs.angleLimitDeg * PI / 180.0).toFloat()
    val label = uvActionLabel(action) ?: return
    context.scope.launch {
        when (action) {
            "seams" -> primitives.uv.autoSeams(id, angleDeg = prefs.angleLimitDeg)
            "mark-seam" -> markOrClearSelectedSeams(id, seam = true)
            "clear-seam" -> markOrClearSelectedSeams(id, seam = false)
            "pelt" -> primitives.uv.unwrapPelt(
                id,
                iterations = prefs.relaxIterations,
                margin = prefs.islandMargin,
                stretcherTension = prefs.peltTension,
            )
            "unwrap" -> primitives.uv.unwrapSlim(id, iterations = prefs.relaxIterations, margin = prefs.islandMargin)
            "lscm" -> primitives.uv.unwrapLscm(id, margin = prefs.islandMargin, relaxIters = prefs.relaxIterations)
            "smart" -> primitives.smartProject(id, angle = angleRad, margin = prefs.islandMargin)
            "box" -> primitives.uv.projectBox(id, scale = 1f)
            "cylinder" -> primitives.uv.projectCylindrical(id)
            "sphere" -> primitives.uv.projectSpherical(id)
            "reset" -> primitives.uv.resetUvs(id)
            "orient" -> primitives.uv.orientSelected(id)
            "avg-scale" -> primitives.uv.averageIslandsScale(id)
            "relax" -> primitives.uv.relaxUvs(id, iterations = prefs.relaxIterations)
            "pack" -> primitives.uv.packUdim(id, tileCount = prefs.udimTiles, margin = prefs.islandMargin)
        }
        val syncedPaint = if (action !in NO_PAINT_SYNC_ACTIONS) syncPaintAfterUvChange(id) else false
        enforceKernelSelectionInvariant()
        recordGeometryEdit(id, label, coupledPaint = syncedPaint)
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
