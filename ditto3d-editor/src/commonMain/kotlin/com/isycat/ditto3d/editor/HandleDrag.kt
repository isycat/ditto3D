package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.Vec3
import kotlin.concurrent.Volatile

/** A drag of the handles, which stood at [pivot] when it began. It moves [rig], or a part of its only mesh. */
internal class HandleDrag(val pivot: Vec3, val rig: Rig) {
    /**
     * The skeletons whose bones are still where they were when the drag began: the kernel moves them once, at its end. Until then
     * they are drawn where [bonesMovedBy] takes them.
     */
    var waiting: Set<Long> by mutableStateOf(rig.skeletons.toSet())

    /** What the last step of the drag did. */
    var matrix: FloatArray? by mutableStateOf(null)

    /**
     * Where the handles belong on the mesh as the kernel has it now. The pointer is ahead of that. The kernel sets it as it
     * changes the mesh, so that a picture drawn between two changes has the right place.
     */
    @Volatile
    var place: Vec3 = pivot
        private set

    /** The mesh now lies as [matrix] puts it, from where it lay when the drag began. */
    fun moved(matrix: FloatArray) {
        place = pivot.movedBy(matrix)
    }

    fun cancelled() {
        place = pivot
    }
}

/** Where the handles belong in a picture of this state, with [chosen] as the middle of what is selected of the mesh. */
internal fun SceneDocumentState.handlePlace(drag: HandleDrag?, chosen: Vec3?, bones: BonesBySkeleton): Vec3? =
    drag?.place ?: chosen?.takeIf { handlesMoveParts } ?: middleOfSelection(bones)

/** Whether the handles move what is selected of a mesh, and not a whole object. */
internal val SceneDocumentState.handlesMoveParts: Boolean get() = isInMeshSubEdit && activeObject()?.isMesh == true

/** What a drag did so far to the bones of [skeleton], as the picture shows it. Null where they are drawn as they are. */
internal fun SceneEditorDocument.bonesMovedBy(skeleton: Long): FloatArray? {
    val drag = handleDrag?.takeIf { skeleton in it.waiting } ?: return null
    val matrix = drag.matrix ?: return null
    // The picture comes later than the pointer, and the bones have to stay on it.
    val shown = viewportPresentation?.shownHandles?.takeIf { state.gizmoMode == GizmoMode.Move } ?: return matrix
    return (shown - drag.pivot).let { translationMat4(it.x, it.y, it.z) }
}

/** The camera that the model in the view was drawn with. What is drawn over the model goes by it, to stay on the model. */
internal val SceneEditorDocument.shownCamera: OrbitCamera get() = viewportPresentation?.shownCamera ?: camera

/** Where the handles stand on the model as the view shows it, or null when there are none. */
internal fun SceneEditorDocument.shownGizmoOrigin(): Vec3? = activeGizmoOrigin()?.let { viewportPresentation?.shownHandles ?: it }
