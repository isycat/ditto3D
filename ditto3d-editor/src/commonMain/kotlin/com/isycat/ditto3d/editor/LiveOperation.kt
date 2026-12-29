package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import kotlinx.coroutines.launch

/** What an open operation does to its mesh as it is set now. [change] returns what to say once it is kept, if anything. */
internal class OperationResult(val label: String, val scope: EditScope, val change: suspend () -> String?)

/**
 * An operation whose panel is open, and whose result shows on the model while it is. The result is one undo step: a new setting
 * takes the last result back and makes its own, [keep] leaves the last one, and [cancel] takes it back without a trace.
 */
internal class LiveOperation(private val doc: Ditto3dDocument, val meshId: Long) {
    private var wanted: OperationResult? = null
    private var isWaiting = false
    private var isRunning = false
    private var isShown = false

    /** Whether something else was done or undone since, after which the step is no longer this operation's to change. */
    private var isOver = false

    private var done: String? = null
    private var isKept = false

    /** Shows [result], or the mesh as it was where the operation lacks something. */
    fun show(result: OperationResult?) = ask(result)

    /** Whether it lacked something the last time it was set, so that nothing shows. */
    val isWanting: Boolean get() = wanted == null

    fun cancel() = ask(null)

    /** Says what was done, once the last setting is in it. */
    fun keep() {
        isKept = true
        if (!isRunning) sayDone()
    }

    private fun sayDone() {
        done?.takeIf { isShown }?.let(doc::announce)
    }

    /** While the kernel is at work, any number of settings make one more round, with the last of them. */
    private fun ask(result: OperationResult?) {
        wanted = result
        isWaiting = true
        if (isRunning || isOver) return
        isRunning = true
        doc.context.scope.launch {
            try {
                while (isWaiting && !isOver) {
                    isWaiting = false
                    put(wanted)
                }
            } finally {
                isRunning = false
                if (isKept) sayDone()
            }
        }
    }

    private suspend fun put(result: OperationResult?) = doc.holdingPicture {
        if (isShown && !doc.history.discard(this)) {
            isOver = true
            return@holdingPicture
        }
        done = null
        isShown = result != null && doc.history.run(result.label, result.scope.joinedBy(this)) { done = result.change() }
    }
}

/** A mesh that an operation can change, or null after saying why it can't. */
internal fun Ditto3dDocument.operationTarget(id: Long?): SceneObjectInfo? =
    id?.let(state::objectById)?.takeIf { it.isMesh && !refusesEdits(it) }

/**
 * A click beside the model applies the open operation. One on the model belongs to the modeling tools, which cut or pick there.
 * False with none open.
 */
internal fun Ditto3dDocument.clickInOperation(normX: Float, normY: Float, onModel: () -> Unit): Boolean {
    if (!hasOperation) return false
    val ray = camera.screenRay(normX, normY, viewportAspect())
    context.scope.launch {
        if (raycaster.raycastScene(ray.query()) == null) {
            applyOperation()
        } else if (modelingSession.isActive) {
            onModel()
        }
    }
    return true
}

/** The tools that are open in the view. */
internal interface OpenTools {
    /** Closes them all, for another mode. What they show is kept. */
    fun leave()

    /** Closes the operation that is open, for another tool. What it shows is kept. */
    fun leaveOperation()

    /** Takes back what the open operation shows, as undoing does then. False with none open. */
    fun undoOperation(): Boolean

    /** A step was recorded, of the edits that [merge] joins. */
    fun stepRecorded(merge: Any?)
}

internal class SceneOpenTools(private val doc: Ditto3dDocument) : OpenTools {
    override fun leave() = doc.closeOpenTools()

    override fun leaveOperation() {
        doc.applyActionTool()
        doc.weightTransfer?.let { Ditto3dWeightTransfer.apply(doc, it) }
        if (doc.editTool is DataTransfer) doc.editTool = null
        Ditto3dModelingTool.leave(doc)
    }

    override fun undoOperation(): Boolean = when {
        doc.activeActionTool != null -> true.also { doc.cancelActionTool() }
        doc.weightTransfer != null -> true.also { Ditto3dWeightTransfer.cancel(doc) }
        doc.shownEditTool()?.first is DataTransfer -> true.also { doc.cancelEditTool() }
        else -> false
    }

    /** An edit beside the open operation keeps its result, which is a step before that edit now. */
    override fun stepRecorded(merge: Any?) {
        if (merge is LiveOperation) return
        doc.activeActionTool = null
        doc.weightTransfer = null
        if (doc.editTool is DataTransfer) doc.editTool = null
    }
}

/** Keeps the result of the open operation, as Enter and a click beside the model do. One that lacks something goes on waiting. */
internal fun Ditto3dDocument.applyOperation() {
    val transfer = weightTransfer
    when {
        activeActionTool != null -> applyActionTool()
        shownEditTool()?.first is DataTransfer -> confirmEditTool()
        transfer != null -> Ditto3dWeightTransfer.apply(this, transfer)
        modelingSession.isActive -> Ditto3dModelingTool.commitActive(this)
    }
}

/** Whether an operation is open that a click beside the model applies. */
internal val Ditto3dDocument.hasOperation: Boolean
    get() = activeActionTool != null || weightTransfer != null || modelingSession.isActive || shownEditTool()?.first is DataTransfer
