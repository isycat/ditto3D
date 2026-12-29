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
import com.isycat.ditto3d.core.withPaintToggled
import com.isycat.ditto3d.core.withWireframeToggled
import com.isycat.ditto3d.core.zoomToward
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.viewport.PbrChannelSolo
import kotlinx.coroutines.launch

class Ditto3dViewActions internal constructor(internal val doc: SceneEditorDocument) {
    fun setGizmoMode(mode: GizmoMode) {
        doc.openTools.leaveOperation()
        doc.constructionTool = null
        doc.clearHoverCursor()
        doc.transformField = null
        doc.transformFieldClosed = false
        doc.state = doc.state.copy(
            macroMode = MacroMode.Model,
            toolMode = ModelToolMode.MeshEdit,
            gizmoMode = mode,
            activeTool = ActiveToolState(),
        )
        doc.requestRender()
    }

    fun setEditContext(ctx: EditContext) {
        if (ctx.isSubElement && (!doc.state.canSubEdit || !doc.state.modeAllowsSubEdit)) return
        val prevState = doc.state
        val prevDomain = prevState.activeFeatureDomain
        val nextState = prevState.withEditContext(ctx)
        val nextDomain = nextState.activeFeatureDomain
        val ids = nextState.selectedMeshIds
        val domainSwitched = prevDomain != null && nextDomain != null && prevDomain != nextDomain
        val convert = domainSwitched && ids.isNotEmpty()
        doc.clearSubPickAnchor()
        if (convert) {
            doc.updateStateWithDeferredInvariantSync(nextState)
        } else {
            doc.state = nextState
        }
        doc.navigation.recordCurrent()
        if (convert) {
            doc.context.scope.launch {
                for (id in ids) {
                    doc.primitives.setMode(id, MeshMode.Edit)
                    doc.primitives.convertSelection(id, prevDomain, nextDomain)
                }
                doc.enforceKernelSelectionInvariant(doc.state)
                if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
                doc.requestRender()
            }
        } else if (nextState == prevState) {
            doc.context.scope.launch {
                doc.enforceKernelSelectionInvariant(doc.state)
                doc.requestRender()
            }
        }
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
        doc.requestRender()
    }

    fun toggleGrid() {
        val next = doc.state.viewportPrefs.withGridToggled(doc.state.macroMode, doc.state.toolMode)
        doc.state = doc.state.copy(viewportPrefs = next)
        doc.requestFastRender()
    }

    fun toggleWireframeOverlay() {
        val prefs = Ditto3dPreferencesPages.viewportPrefs
        Ditto3dPreferencesPages.viewportPrefs = prefs.withWireframeToggled(doc.state.macroMode, doc.state.toolMode)
        doc.requestRender()
    }

    fun frameSelection() {
        val target = doc.state.activeObject() ?: doc.state.order.firstOrNull()?.let(doc.state::objectById) ?: return
        val targetBounds = target.boundsWith(doc.bonesBySkeletonId)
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

fun Ditto3dViewActions.togglePaint() {
    val next = doc.state.viewportPrefs.withPaintToggled(doc.state.macroMode, doc.state.toolMode)
    doc.state = doc.state.copy(viewportPrefs = next)
    doc.requestRender()
}

fun Ditto3dViewActions.toggleBackground() {
    val preferred = Ditto3dPreferencesPages.viewportPrefs.showBackground
    val next = doc.state.viewportPrefs.withBackgroundToggled(doc.state.macroMode, doc.state.toolMode, preferred)
    doc.state = doc.state.copy(viewportPrefs = next)
    doc.requestFastRender()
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

fun Ditto3dViewActions.setCustomChannelSolo(name: String?) {
    if (name == null) {
        doc.customChannelSolo = null
        doc.channelSolo = PbrChannelSolo.Lit
        doc.requestFastRender()
        return
    }
    doc.customChannelSolo = name
    doc.channelSolo = PbrChannelSolo.BaseColor
    val sets = doc.state.activeObjectId?.let(doc::shownPaintSets)
    val paint = (doc as? Ditto3dDocument)?.paint
    if (sets != null && paint != null) {
        doc.context.scope.launch {
            for (set in sets) if (paint.hasLayers(set)) paint.refreshCustomSoloTexture(set, name)
            doc.requestFastRender()
        }
    } else {
        doc.requestFastRender()
    }
}
