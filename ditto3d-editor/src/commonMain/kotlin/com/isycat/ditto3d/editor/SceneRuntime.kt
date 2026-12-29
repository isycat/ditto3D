package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.SceneFileReader
import com.isycat.ditto3d.core.ScenePrimitives
import com.isycat.ditto3d.core.SkeletonClip
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.WorldBone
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
    suspend fun exportProject(contents: ProjectContents): KernelProject
    suspend fun readUvOverlay(meshId: Long): UvOverlaySnapshot
    suspend fun readUvPreview(meshId: Long): Pair<UvOverlaySnapshot, ImageBitmap?>
    fun requestFastRender()
    fun requestRender()
    fun updateBrushCursor(cursor: SculptCursorState?)
    val skeletons: SkeletonOperations
    fun close()
}

internal interface SkeletonHistory {
    /** The position of a skeleton in its history in the kernel: a new one if it changed since it was last asked for. */
    suspend fun position(skeletonId: Long): Long
    suspend fun seek(skeletonId: Long, position: Long)
}

internal interface ClipOperations {
    suspend fun clips(skeletonId: Long): List<SkeletonClip>
}

internal interface SkeletonMoves {
    /** Moves, turns and scales a whole skeleton with a column-major matrix. It keeps its pose. */
    suspend fun transform(skeletonId: Long, matrix: FloatArray)

    /** Tells a mesh that it and its skeleton were moved together, so that the bones bend it as before. Part of an edit of the mesh. */
    suspend fun transformSkin(meshId: Long, matrix: FloatArray)
}

internal interface SkeletonOperations :
    SkeletonHistory,
    SkeletonMoves,
    ClipOperations {
    suspend fun addBone(skeletonId: Long, parent: Int, head: Vec3, tail: Vec3): Int
    suspend fun worldBones(skeletonId: Long): List<WorldBone>

    /** Changes the rest of a bone so that it goes to [place] in the pose it has now. */
    suspend fun placeBone(skeletonId: Long, bone: Int, place: WorldBone)

    /** Gives the skeleton object a skeleton that was read from a project. */
    suspend fun adopt(skeletonId: Long, handle: Long)

    /** Gives the skeleton object [copy] a skeleton with the bones and the pose of that of [skeletonId]. */
    suspend fun duplicate(skeletonId: Long, copy: Long)
    suspend fun bindSkin(skeletonId: Long, meshId: Long): Boolean
    suspend fun weightDab(meshId: Long, dab: WeightPaintDabArgs)

    /**
     * Edits a skeleton in the kernel. "skin" bends [meshId] as the bones are posed now. "rest-mesh" makes the shape that [meshId]
     * has now its rest, and "apply-pose" does the same for the bones. "retire-bone" takes [bone] out of use, but it keeps its number.
     */
    suspend fun editSkeleton(skeletonId: Long, op: String, meshId: Long, bone: Int)
    suspend fun pose(skeletonId: Long, meshId: Long, bone: Int, angles: Vec3)
    suspend fun rename(skeletonId: Long, bone: Int, name: String)
}
