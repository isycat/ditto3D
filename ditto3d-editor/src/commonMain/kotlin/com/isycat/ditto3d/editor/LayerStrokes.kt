package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.strokes.LayerStep
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.strokes.StepContent
import com.isycat.ditto3d.core.strokes.StrokeRun
import com.isycat.ditto3d.i18n.Ditto3dStrings

private const val STROKE_SLOTS = 1 shl 26
private const val MASK_STROKE_SLOTS = 1 shl 27

/** Whose steps are meant: those of a layer, or those of its mask. */
internal data class StepsOwner(val set: PaintSet, val layerId: Int, val ofMask: Boolean) {
    val slot: Int get() = layerId + if (ofMask) MASK_STROKE_SLOTS else STROKE_SLOTS
}

/** How the chosen layer and its mask were painted, for the panel. */
internal class ShownSteps(private val layers: ScenePaintLayers) {
    private var steps: Map<StepsOwner, LayerSteps> by mutableStateOf(emptyMap())

    /** Counts the times when steps may have changed. */
    var revision by mutableIntStateOf(0)
        private set

    fun of(owner: StepsOwner): LayerSteps? = steps[owner]

    fun mayHaveChanged() {
        revision++
    }

    /** Reads the steps of [owner] and forgets those of other layers. */
    suspend fun read(owner: StepsOwner) {
        val before = revision
        val read = layers.readSteps(owner.set, owner.layerId, owner.ofMask)
        if (before != revision || layers.liveEdits.isWaiting(owner.set, owner.slot)) return
        val others = steps.filterKeys { it.set == owner.set && it.layerId == owner.layerId && it != owner }
        steps = if (read == null) others else others + (owner to read)
    }

    /** Shows a change at once, whose edit is still to come. False if it changes nothing. */
    fun show(owner: StepsOwner, change: (LayerSteps) -> LayerSteps): Boolean {
        val now = steps[owner] ?: return true
        val next = change(now)
        if (next == now) return false
        steps = steps + (owner to next)
        return true
    }
}

/** Changes the steps of a layer or a mask, shows that at once and paints it anew. Edits with the same [drag] in a row are one undo step. */
internal fun ScenePaintLayers.changeSteps(owner: StepsOwner, label: String, drag: Any? = null, change: (LayerSteps) -> LayerSteps) {
    if (!shownSteps.show(owner, change)) return
    val continues = continuesDrag(drag?.let { owner to it })
    val edit = LayerEdit.Steps(owner.layerId, owner.ofMask, label.takeUnless { continues }, change = change)
    updateLive(owner.set, owner.slot, edit)
}

/** Changes the step at [index], counted from the lowest. */
internal fun ScenePaintLayers.changeStep(owner: StepsOwner, index: Int, drag: Any? = null, change: (LayerStep) -> LayerStep) =
    changeSteps(owner, Ditto3dStrings.strokesChange(), drag?.let { index to it }) { now ->
        now.copy(steps = now.steps.mapIndexed { at, step -> if (at == index) change(step) else step })
    }

internal fun ScenePaintLayers.removeStep(owner: StepsOwner, index: Int) = changeSteps(owner, Ditto3dStrings.strokesRemove()) { now ->
    now.copy(steps = now.steps.filterIndexed { at, _ -> at != index })
}

/** Puts the steps into another [order], which holds the place that each of them has now. */
internal fun ScenePaintLayers.orderSteps(owner: StepsOwner, order: List<Int>) = changeSteps(owner, Ditto3dStrings.strokesReorder()) { now ->
    if (order.size == now.steps.size) now.copy(steps = order.map(now.steps::get)) else now
}

/** This step with the run at [index] changed, or with all of its runs changed if that is null. */
internal fun LayerStep.withRuns(index: Int?, change: (StrokeRun) -> StrokeRun): LayerStep {
    val strokes = content as? StepContent.Strokes ?: return this
    return copy(
        content = strokes.copy(
            runs = strokes.runs.mapIndexed { at, run ->
                if (index == null ||
                    at == index
                ) {
                    change(run)
                } else {
                    run
                }
            },
        ),
    )
}
