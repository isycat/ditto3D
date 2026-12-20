package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ActiveToolState
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.OrbitStyle
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.ViewPreset
import com.isycat.ditto3d.core.isSubElement
import com.isycat.ditto3d.core.lockedAbout
import com.isycat.ditto3d.core.orbitAbout
import com.isycat.ditto3d.core.zoomToward
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.viewport.PbrChannelSolo
import kotlinx.coroutines.launch

class Ditto3dViewActions internal constructor(internal val doc: SceneEditorDocument) {
    fun setGizmoMode(mode: GizmoMode) {
        doc.clearHoverCursor()
        doc.state = doc.state.copy(
            macroMode = MacroMode.Model,
            toolMode = ModelToolMode.MeshEdit,
            gizmoMode = mode,
            activeTool = ActiveToolState(),
        )
        doc.requestRender()
    }

    fun setEditContext(ctx: EditContext) {
        if (ctx.isSubElement && !doc.state.canSubEdit) return
        val prevCtx = doc.state.editContext
        doc.clearSubPickAnchor()
        doc.state = doc.state.withEditContext(ctx)
        doc.navigation.recordCurrent()
        val ids = doc.state.selectedIds
            .ifEmpty { listOfNotNull(doc.state.activeObjectId) }
            .filter { doc.state.objectById(it)?.isMesh == true }
        if (ids.isNotEmpty()) {
            val prevDomain = domainOrNull(prevCtx)
            val nextDomain = domainOrNull(ctx)
            doc.context.scope.launch {
                val meshMode = if (nextDomain != null) MeshMode.Edit else MeshMode.Object
                for (id in ids) {
                    doc.primitives.setMode(id, meshMode)
                    if (prevDomain != null && nextDomain != null && prevDomain != nextDomain) {
                        doc.primitives.convertSelection(id, prevDomain, nextDomain)
                        for (d in SelectionDomain.entries) {
                            if (d != nextDomain) doc.primitives.clearSelection(id, d)
                        }
                    }
                }
                if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
                doc.requestRender()
            }
        }
    }

    private fun domainOrNull(ctx: EditContext): SelectionDomain? = when (ctx) {
        EditContext.Vertex -> SelectionDomain.Vertex
        EditContext.Edge -> SelectionDomain.Edge
        EditContext.Face -> SelectionDomain.Face
        else -> null
    }

    fun setProjection(mode: ProjectionMode) {
        val nextCam = doc.camera.copy(projection = mode)
        doc.camera = nextCam
        doc.state = doc.state.copy(
            camera = nextCam,
            viewportPrefs = doc.state.viewportPrefs.copy(projection = mode),
        )
        doc.requestFastRender()
    }

    fun setOrbitStyle(style: OrbitStyle) {
        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(orbitStyle = style))
    }

    fun updateShading(shading: ShadingMode) {
        val next = doc.state.viewportPrefs.withShadingFor(doc.state.macroMode, doc.state.toolMode, shading)
        doc.state = doc.state.copy(viewportPrefs = next)
        doc.requestRender()
    }

    fun setChannelSolo(solo: PbrChannelSolo) {
        doc.customChannelSolo = null
        doc.channelSolo = solo
        doc.requestFastRender()
    }

    fun toggleGrid() {
        val next = doc.state.viewportPrefs.withGridToggled(doc.state.macroMode, doc.state.toolMode)
        doc.state = doc.state.copy(viewportPrefs = next)
        doc.requestFastRender()
    }

    fun toggleWireframeOverlay() {
        doc.state = doc.state.copy(
            viewportPrefs = doc.state.viewportPrefs.copy(showWireframeOverlay = !doc.state.viewportPrefs.showWireframeOverlay),
        )
        doc.requestRender()
    }

    fun frameSelection() {
        val targetBounds = doc.state.activeObject()?.bounds
            ?: doc.state.order.firstOrNull()?.let { doc.state.objectById(it)?.bounds }
            ?: return
        val nextCam = doc.camera.frameBounds(targetBounds)
        doc.camera = nextCam
        doc.state = doc.state.copy(camera = nextCam)
        doc.requestFastRender()
    }

    fun updateCamera(transform: (OrbitCamera) -> OrbitCamera) {
        // Update isolated camera state only so orbiting/panning/zooming never recomposes Inspector/Hierarchy/ActionBar.
        doc.camera = transform(doc.camera)
        doc.requestFastRender()
    }
}

fun Ditto3dViewActions.toggleXRay() {
    val cur = doc.state.viewportPrefs.shadingFor(doc.state.macroMode, doc.state.toolMode)
    val fallback = when {
        doc.state.macroMode != MacroMode.Model -> ShadingMode.StudioPbr
        doc.state.toolMode == ModelToolMode.MeshEdit -> ShadingMode.SolidSimple
        doc.state.toolMode == ModelToolMode.Sculpt -> ShadingMode.SculptClay
        else -> ShadingMode.StudioPbr
    }
    val next = if (cur == ShadingMode.XRay) fallback else ShadingMode.XRay
    updateShading(next)
}

fun Ditto3dViewActions.toggleProjection() {
    val next = if (doc.camera.isOrthographic) ProjectionMode.Perspective else ProjectionMode.Orthographic
    setProjection(next)
}

fun Ditto3dViewActions.toggleOrthoWhenFaceOn() {
    val next = !doc.state.viewportPrefs.orthoWhenFaceOn
    val nextCam = doc.camera.copy(orthoWhenFaceOn = next)
    doc.camera = nextCam
    doc.state = doc.state.copy(
        camera = nextCam,
        viewportPrefs = doc.state.viewportPrefs.copy(orthoWhenFaceOn = next),
    )
    doc.requestRender()
}

fun Ditto3dViewActions.setOrbitAbout(about: OrbitAbout) {
    doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(orbitAbout = about))
}

fun Ditto3dViewActions.orbitWithPrefs(deltaYawRad: Float, deltaPitchRad: Float) {
    val pivot = when (doc.state.viewportPrefs.orbitAbout) {
        OrbitAbout.Selection -> doc.state.activeObject()?.bounds?.center ?: doc.camera.target
        OrbitAbout.Cursor -> doc.sculptCursor?.center ?: doc.state.activeObject()?.bounds?.center ?: doc.camera.target
        OrbitAbout.View -> doc.camera.target
    }
    updateCamera { cam ->
        cam.orbitAbout(pivot, deltaYawRad, deltaPitchRad).lockedAbout(pivot)
    }
}

fun Ditto3dViewActions.zoomAt(factor: Float, normX: Float, normY: Float) {
    val aspect = doc.viewportAspect()
    val under = doc.sculptCursor?.center
    updateCamera { it.zoomToward(factor, normX, normY, aspect, under) }
}

fun Ditto3dViewActions.snapCamera(preset: ViewPreset) {
    val nextCam = doc.camera.snapTo(preset)
    doc.camera = nextCam
    doc.state = doc.state.copy(camera = nextCam)
    doc.requestFastRender()
}

fun Ditto3dViewActions.toggleShowFps() {
    doc.state = doc.state.copy(
        viewportPrefs = doc.state.viewportPrefs.copy(showFps = !doc.state.viewportPrefs.showFps),
    )
}

fun Ditto3dViewActions.setCustomChannelSolo(name: String?) {
    if (name == null) {
        doc.customChannelSolo = null
        doc.channelSolo = PbrChannelSolo.Lit
        doc.requestFastRender()
        return
    }
    doc.customChannelSolo = name
    doc.channelSolo = PbrChannelSolo.BaseColor
    val meshId = doc.state.activeObjectId
    val paint = (doc as? Ditto3dDocument)?.paint
    if (meshId != null && paint != null) {
        doc.context.scope.launch {
            paint.refreshCustomSoloTexture(meshId, name)
            doc.requestFastRender()
        }
    } else {
        doc.requestFastRender()
    }
}
