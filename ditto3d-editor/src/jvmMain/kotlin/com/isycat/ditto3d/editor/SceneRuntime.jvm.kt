package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneFileReader
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.DittoSceneRig
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.kernel.computeEnvelopeWeights
import com.isycat.ditto3d.kernel.evalWorldBones
import com.isycat.ditto3d.kernel.poseBoneEulerAndSkin
import com.isycat.ditto3d.kernel.recalculateRoll
import com.isycat.ditto3d.kernel.setWeightPreview
import com.isycat.ditto3d.kernel.subdivideBone
import com.isycat.ditto3d.kernel.symmetrizeX
import com.isycat.ditto3d.kernel.weightPaintDab
import com.isycat.ditto3d.viewport.DirectViewportBridge
import com.isycat.ditto3d.viewport.GpuViewportThread
import com.isycat.ditto3d.viewport.RenderMeshInput
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.UvCanvasRenderer
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.ViewportPresentation
import com.isycat.ditto3d.viewport.ViewportRenderRequest
import com.isycat.ditto3d.viewport.toSnapshot
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

internal actual class SceneRuntime actual constructor(private val doc: Ditto3dDocument) {
    internal val actor = JvmSceneActor()
    actual val raycaster: SceneRaycaster get() = actor
    actual val meshExporter: MeshExporter get() = actor
    actual suspend fun exportProject() = doc.paint.exportPaintedScene()
    actual fun updateBrushCursor(cursor: SculptCursorState?) = directViewport.updateBrushCursor(cursor)
    actual val viewportPresentation: ViewportPresentation? get() = directViewport
    internal val directViewport: DirectViewportBridge = DirectViewportBridge()
    internal val gpuThread = GpuViewportThread(actor.nativeLock, directViewport, actor::activeScene)
    internal var materialStack: DittoSceneMaterialStack? = null
    internal val rigsByObjectId: MutableMap<Long, DittoSceneRig> = LinkedHashMap()
    internal val rig: DittoSceneRig?
        get() = Ditto3dHierarchyOps.activeSkeletonId(doc)?.let { rigsByObjectId[it] } ?: rigsByObjectId.values.firstOrNull()

    actual val hasRenderedFrame: Boolean get() = directViewport.hasFrame || doc.frameBitmap != null

    @Volatile
    internal var directMeshInputs: List<RenderMeshInput> = emptyList()

    actual val primitives: ScenePrimitives get() = actor
    actual suspend fun readUvOverlay(meshId: Long): UvOverlaySnapshot = actor.runOnKernel { it.surface.syncUvOverlay(meshId).toSnapshot() }

    actual suspend fun readUvPreview(meshId: Long): Pair<UvOverlaySnapshot, ImageBitmap?> = actor.runOnKernel { scene ->
        val snapshot = scene.surface.syncUvOverlay(meshId).toSnapshot()
        val backdrop = doc.texturesByMesh[meshId]?.firstOrNull()?.baseColor
        snapshot to UvCanvasRenderer.render(UV_PREVIEW_PX, snapshot, backdrop)
    }

    actual val sceneFiles: SceneFileReader get() = actor

    actual fun requestFastRender() {
        if (directMeshInputs.isEmpty()) requestRender() else doc.submitGpuFrame(asyncPbo = true)
    }

    actual fun requestRender(): Unit = with(doc) {
        val ticket = actor.nextRevision()
        val snapshotState = state
        val texMap = texturesByMesh
        val inSubEdit = snapshotState.macroMode == MacroMode.Uv || (
            snapshotState.toolMode == ModelToolMode.MeshEdit &&
                snapshotState.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
            )
        context.scope.launch {
            val synced = actor.runLatest(ticket) { scene ->
                syncRenderMeshInputs(scene, snapshotState, texMap, inSubEdit)
            } ?: return@launch
            subSelectionCounts = if (inSubEdit) synced.subCounts else SubSelectionCounts()
            subSelectionCentroid = if (inSubEdit) synced.subCentroid else null
            val latestTexMap = texturesByMesh
            directMeshInputs = synced.meshes.map { input ->
                val latest = latestTexMap[input.id]
                if (!latest.isNullOrEmpty() && input.materialTextures.isEmpty()) input.copy(materialTextures = latest) else input
            }
            submitGpuFrame(asyncPbo = false)
        }
        Unit
    }

    actual val skeletons: SkeletonOperations = object : SkeletonOperations {
        override suspend fun addBone(skeletonId: Long, parent: Int, head: Vec3, tail: Vec3): Int = actor.runOnKernel { scene ->
            val rig = rigsByObjectId.getOrPut(skeletonId) { scene.studio.createRig() }
            rig.addBone(parent, floatArrayOf(head.x, head.y, head.z), floatArrayOf(tail.x, tail.y, tail.z)).toInt()
        }

        override suspend fun worldBones(skeletonId: Long): List<Pair<Vec3, Vec3>> = actor.runOnKernel {
            rigsByObjectId[skeletonId]?.evalWorldBones().orEmpty().map { (h, t) ->
                Vec3(h[0], h[1], h[2]) to Vec3(t[0], t[1], t[2])
            }
        }

        override suspend fun bindSkin(skeletonId: Long, meshId: Long): Boolean = actor.runOnKernel {
            val rig = rigsByObjectId[skeletonId] ?: return@runOnKernel false
            rig.computeHeatWeights(meshId) && rig.evaluateAndSkin(meshId, useDqs = true)
        }

        override suspend fun weightDab(meshId: Long, dab: WeightPaintDabArgs) {
            actor.runOnKernel { scene ->
                scene.weightPaintDab(meshId, dab)
                scene.setWeightPreview(meshId, dab.group.toInt())
            }
        }

        override suspend fun editSkeleton(skeletonId: Long, op: String, meshId: Long, bone: Int) {
            actor.runOnKernel {
                val target = rigsByObjectId[skeletonId] ?: return@runOnKernel
                when (op) {
                    "subdiv-bone" -> target.subdivideBone(bone.toShort(), 1)
                    "sym-x" -> target.symmetrizeX()
                    "recalc-roll" -> target.recalculateRoll()
                    "env-weights" -> target.computeEnvelopeWeights(meshId)
                }
                Unit
            }
        }

        override suspend fun pose(skeletonId: Long, meshId: Long, bone: Int, angles: Vec3) {
            actor.runOnKernel {
                rigsByObjectId[skeletonId]?.poseBoneEulerAndSkin(meshId, bone.toShort(), angles.x, angles.y, angles.z)
            }
        }
    }

    actual fun close() {
        runCatching { gpuThread.close() }
        actor.nativeLock.lock()
        try {
            doc.paint.closeAll()
            materialStack?.close()
            rig?.close()
        } finally {
            actor.nativeLock.unlock()
        }
        actor.close()
    }

    private companion object {
        const val UV_PREVIEW_PX = 512
    }
}

internal val Ditto3dDocument.actor get() = platform.actor
internal val Ditto3dDocument.gpuThread get() = platform.gpuThread
internal val Ditto3dDocument.directViewport get() = platform.directViewport
internal val Ditto3dDocument.rig get() = platform.rig
internal val Ditto3dDocument.rigsByObjectId get() = platform.rigsByObjectId
internal var Ditto3dDocument.materialStack: DittoSceneMaterialStack?
    get() = platform.materialStack
    set(value) {
        platform.materialStack = value
    }
internal var Ditto3dDocument.directMeshInputs: List<RenderMeshInput>
    get() = platform.directMeshInputs
    set(value) {
        platform.directMeshInputs = value
    }
internal fun Ditto3dDocument.buildViewportRenderRequest(w: Int, h: Int): ViewportRenderRequest {
    val snap = state
    val inUvMode = snap.macroMode == MacroMode.Uv
    val inSubEdit = inUvMode || (
        snap.toolMode == ModelToolMode.MeshEdit &&
            snap.editContext in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face)
        )
    val uvEditCtx = snap.editContext.takeIf { it in setOf(EditContext.Vertex, EditContext.Edge, EditContext.Face) } ?: EditContext.Face
    val effectiveEditCtx = if (inUvMode) uvEditCtx else snap.editContext
    val showMaterialBumps = true
    val customSolo = customChannelSolo
    val effectiveMeshes = if (customSolo != null) {
        directMeshInputs.map { input ->
            val soloTex = customSoloTextures[input.id]
            if (soloTex != null) {
                val slots = input.materialTextures
                val updated = if (slots.isEmpty()) {
                    listOf(com.isycat.ditto3d.viewport.PbrTextureSet(baseColor = soloTex))
                } else {
                    slots.map { it.copy(baseColor = soloTex) }
                }
                input.copy(materialTextures = updated)
            } else {
                input
            }
        }
    } else {
        directMeshInputs
    }
    val effectiveSolo = if (customSolo != null) com.isycat.ditto3d.viewport.PbrChannelSolo.BaseColor else channelSolo
    return ViewportRenderRequest(
        width = w,
        height = h,
        camera = camera,
        meshes = effectiveMeshes,
        shading = snap.viewportPrefs.shadingFor(snap.macroMode, snap.toolMode),
        showGrid = snap.viewportPrefs.showGridFor(snap.macroMode, snap.toolMode),
        showWireframeOverlay = snap.viewportPrefs.showWireframeOverlay || inSubEdit,
        editContext = effectiveEditCtx,
        inSubEdit = inSubEdit,
        channelSolo = effectiveSolo,
        sculptCursor = null,
        symmetryOverlay = symmetryPlane(snap),
        showMaterialBumps = showMaterialBumps,
        bloom = snap.viewportPrefs.bloom,
        elevateSelected = shouldElevateSelected(snap),
        constructionOverlays = Ditto3dConstructionOps.collectOverlays(snap),
        boneSegments = Ditto3dHierarchyOps.collectBoneOverlays(this),
        measureOverlay = measureSession.toOverlayData(),
    )
}

internal fun Ditto3dDocument.submitGpuFrame(asyncPbo: Boolean) {
    if (directViewport.isDirectGlAvailable()) {
        directViewport.invalidateScene()
        return
    }
    directViewport.bumpSceneVersion()
    gpuThread.submit(asyncPbo = asyncPbo) {
        buildViewportRenderRequest(viewportWidthPx(), viewportHeightPx())
    }
}
