package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.UvTransformStep
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import kotlinx.coroutines.launch

/**
 * The steps of a drag in the UV view. A step that comes while the kernel is still busy waits, and all that wait are made at once,
 * so that the view stays with the pointer on large meshes too.
 */
internal class UvDrag(private val doc: Ditto3dDocument) {
    /** The steps on [meshId] that are still to come. A step is a [UvTransformStep] or a [UvSculptDabSpec]. */
    private class Waiting(val meshId: Long) {
        val steps = ArrayDeque<Any>()
    }

    private var waiting: Waiting? = null

    fun transform(meshId: Long, step: UvTransformStep) = add(meshId) { steps ->
        val joined = (steps.lastOrNull() as? UvTransformStep)?.joinedWith(step)
        if (joined != null) steps.removeLast()
        steps.addLast(joined ?: step)
    }

    fun sculpt(meshId: Long, dab: UvSculptDabSpec) = add(meshId) { it.addLast(dab) }

    /** What comes now is made after the steps so far, and the steps after it don't join them. */
    fun pause() {
        waiting = null
    }

    private fun add(meshId: Long, step: (ArrayDeque<Any>) -> Unit) {
        waiting?.takeIf { it.meshId == meshId }?.let {
            step(it.steps)
            return
        }
        val added = Waiting(meshId).also { step(it.steps) }
        waiting = added
        doc.context.scope.launch {
            doc.history.continueGesture(EditScope.meshAndPaint(meshId)) {
                if (waiting === added) waiting = null
                make(added)
            }
        }
    }

    private suspend fun make(added: Waiting) {
        val uv = doc.primitives.uv
        for (step in added.steps) {
            when (step) {
                is UvTransformStep -> uv.transformSelected(added.meshId, step)
                is UvSculptDabSpec -> uv.sculptDab(added.meshId, step)
            }
        }
        doc.showUvOverlay(added.meshId, fast = added.steps.last() is UvSculptDabSpec)
    }
}

internal fun Ditto3dDocument.transformSelectedUvs(step: UvTransformStep) {
    uvDrag.transform(editedUvMesh() ?: return, step)
}

internal fun Ditto3dDocument.runUvSculptDab(spec: UvSculptDabSpec) {
    uvDrag.sculpt(editedUvMesh() ?: return, spec)
}

internal fun Ditto3dDocument.finishUvTransform() {
    val id = state.activeObjectId ?: return
    uvDrag.pause()
    context.scope.launch {
        history.endGesture(Ditto3dStrings.uvTransform()) { syncPaintAfterUvChange(id) }
        refreshUvPreview()
        requestRender()
    }
}

/** Takes back what the drag did since it began. */
internal fun Ditto3dDocument.cancelUvTransform() {
    uvDrag.pause()
    context.scope.launch {
        history.endGesture(Ditto3dStrings.uvTransform(), cancelled = true)
        refreshUvPreview()
        requestRender()
    }
}

/**
 * One step that does what this one and [next] do, or null where there is none. Each kind keeps the middle of the selection, around
 * which the kernel turns and scales, or moves it along.
 */
internal fun UvTransformStep.joinedWith(next: UvTransformStep): UvTransformStep? {
    val undo = recordUndo || next.recordUndo
    return when {
        onlyMoves && next.onlyMoves -> copy(du = du + next.du, dv = dv + next.dv, recordUndo = undo)
        onlyTurns && next.onlyTurns -> copy(rotRad = rotRad + next.rotRad, recordUndo = undo)
        onlyScales && next.onlyScales -> copy(scaleU = scaleU * next.scaleU, scaleV = scaleV * next.scaleV, recordUndo = undo)
        else -> null
    }
}

private val UvTransformStep.moves get() = du != 0f || dv != 0f
private val UvTransformStep.turns get() = rotRad != 0f
private val UvTransformStep.scales get() = scaleU != 1f || scaleV != 1f
private val UvTransformStep.onlyMoves get() = !turns && !scales
private val UvTransformStep.onlyTurns get() = !moves && !scales
private val UvTransformStep.onlyScales get() = !moves && !turns
