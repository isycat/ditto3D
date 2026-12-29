package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.Vec3
import kotlin.concurrent.Volatile

/** A drag of the handles, which stood at [pivot] when it began. */
internal class HandleDrag(val pivot: Vec3) {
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
internal fun SceneDocumentState.handlePlace(drag: HandleDrag?, chosen: Vec3?): Vec3? =
    drag?.place ?: chosen?.takeIf { isInMeshSubEdit } ?: middleOfSelection()

/** The camera that the model in the view was drawn with. What is drawn over the model goes by it, to stay on the model. */
internal val SceneEditorDocument.shownCamera: OrbitCamera get() = viewportPresentation?.shownCamera ?: camera

/** Where the handles stand on the model as the view shows it, or null when there are none. */
internal fun SceneEditorDocument.shownGizmoOrigin(): Vec3? = activeGizmoOrigin()?.let { viewportPresentation?.shownHandles ?: it }
