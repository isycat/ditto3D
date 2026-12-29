package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.SceneFileReader
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WasmSceneActor
import com.isycat.ditto3d.core.WorldBone
import com.isycat.ditto3d.core.addBone
import com.isycat.ditto3d.core.adoptSkeleton
import com.isycat.ditto3d.core.bindSkin
import com.isycat.ditto3d.core.duplicateSkeleton
import com.isycat.ditto3d.core.editSkeleton
import com.isycat.ditto3d.core.placeBone
import com.isycat.ditto3d.core.pose
import com.isycat.ditto3d.core.renameBone
import com.isycat.ditto3d.core.seekSkeleton
import com.isycat.ditto3d.core.skeletonClips
import com.isycat.ditto3d.core.skeletonPosition
import com.isycat.ditto3d.core.transformSkeleton
import com.isycat.ditto3d.core.transformSkin
import com.isycat.ditto3d.core.weightDab
import com.isycat.ditto3d.core.worldBones
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.ViewportPresentation
import com.isycat.ditto3d.viewport.WebViewport

internal actual class SceneRuntime actual constructor(private val doc: Ditto3dDocument) {
    internal val actor = WasmSceneActor()
    internal val sceneView = BrowserSceneView(doc, actor)
    actual val viewportPresentation: ViewportPresentation? get() = sceneView.presentation
    actual val raycaster: SceneRaycaster get() = actor
    actual val meshExporter: MeshExporter get() = actor
    actual val primitives: ScenePrimitives get() = actor
    actual val sceneFiles: SceneFileReader get() = actor

    actual suspend fun exportProject(contents: ProjectContents) = doc.paint.exportKernelProject(contents)
    actual fun requestFastRender() = sceneView.refreshFrame()
    actual fun requestRender() = sceneView.refreshMeshes()
    actual fun updateBrushCursor(cursor: SculptCursorState?) {
        (viewportPresentation as? WebViewport)?.setBrushCursor(cursor)
    }

    actual suspend fun readUvOverlay(meshId: Long): UvOverlaySnapshot {
        val (pairs, flags) = actor.uvOverlay(meshId)
        return UvOverlaySnapshot(pairs, flags, flags.size)
    }

    actual suspend fun readUvPreview(meshId: Long): Pair<UvOverlaySnapshot, ImageBitmap?> = readUvOverlay(meshId) to null

    actual val skeletons: SkeletonOperations = object : SkeletonOperations {
        override suspend fun addBone(skeletonId: Long, parent: Int, head: Vec3, tail: Vec3) = actor.addBone(skeletonId, parent, head, tail)
        override suspend fun adopt(skeletonId: Long, handle: Long) = actor.adoptSkeleton(skeletonId, handle)
        override suspend fun duplicate(skeletonId: Long, copy: Long) = actor.duplicateSkeleton(skeletonId, copy)
        override suspend fun worldBones(skeletonId: Long) = actor.worldBones(skeletonId)
        override suspend fun placeBone(skeletonId: Long, bone: Int, place: WorldBone) = actor.placeBone(skeletonId, bone, place)
        override suspend fun transform(skeletonId: Long, matrix: FloatArray) = actor.transformSkeleton(skeletonId, matrix)
        override suspend fun transformSkin(meshId: Long, matrix: FloatArray) = actor.transformSkin(meshId, matrix)
        override suspend fun bindSkin(skeletonId: Long, meshId: Long) = actor.bindSkin(skeletonId, meshId)
        override suspend fun weightDab(meshId: Long, dab: WeightPaintDabArgs) = actor.weightDab(meshId, dab)

        override suspend fun editSkeleton(skeletonId: Long, op: String, meshId: Long, bone: Int) =
            actor.editSkeleton(skeletonId, op, meshId, bone)

        override suspend fun pose(skeletonId: Long, meshId: Long, bone: Int, angles: Vec3) = actor.pose(skeletonId, meshId, bone, angles)
        override suspend fun rename(skeletonId: Long, bone: Int, name: String) = actor.renameBone(skeletonId, bone, name)
        override suspend fun clips(skeletonId: Long) = actor.skeletonClips(skeletonId)
        override suspend fun position(skeletonId: Long) = actor.skeletonPosition(skeletonId)
        override suspend fun seek(skeletonId: Long, position: Long) = actor.seekSkeleton(skeletonId, position)
    }

    actual fun close() {
        sceneView.close()
        doc.paint.closeAll()
        actor.close()
    }

    actual val hasRenderedFrame get() = (viewportPresentation as? WebViewport)?.hasFrame == true

    private companion object {
        const val UV_PREVIEW_PX = 512
    }
}

internal val Ditto3dDocument.actor get() = platform.actor
