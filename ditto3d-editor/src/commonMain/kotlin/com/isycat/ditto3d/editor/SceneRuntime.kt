package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.SceneFileReader
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.MeshExporter
import com.isycat.ditto3d.kernel.SceneRaycaster
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.viewport.SculptCursorState
import com.isycat.ditto3d.viewport.UvOverlaySnapshot
import com.isycat.ditto3d.viewport.ViewportPresentation

internal expect class SceneRuntime(doc: Ditto3dDocument) {
    val hasRenderedFrame: Boolean
    val viewportPresentation: ViewportPresentation?
    val primitives: ScenePrimitives
    val sceneFiles: SceneFileReader
    val raycaster: SceneRaycaster
    val meshExporter: MeshExporter
    suspend fun exportProject(): ByteArray
    suspend fun readUvOverlay(meshId: Long): UvOverlaySnapshot
    suspend fun readUvPreview(meshId: Long): Pair<UvOverlaySnapshot, ImageBitmap?>
    fun requestFastRender()
    fun requestRender()
    fun updateBrushCursor(cursor: SculptCursorState?)
    val skeletons: SkeletonOperations
    fun close()
}

internal interface SkeletonOperations {
    suspend fun addBone(skeletonId: Long, parent: Int, head: Vec3, tail: Vec3): Int
    suspend fun worldBones(skeletonId: Long): List<Pair<Vec3, Vec3>>
    suspend fun bindSkin(skeletonId: Long, meshId: Long): Boolean
    suspend fun weightDab(meshId: Long, dab: WeightPaintDabArgs)
    suspend fun editSkeleton(skeletonId: Long, op: String, meshId: Long, bone: Int)
    suspend fun pose(skeletonId: Long, meshId: Long, bone: Int, angles: Vec3)
}
