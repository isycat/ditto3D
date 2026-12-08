package com.isycat.ditto3d.core

data class SelectionGroup(val slot: Int, val name: String, val objectIds: Set<Long>)

data class SelectionGroupsState(val groups: Map<Int, SelectionGroup> = emptyMap(), val activeSlot: Int? = null) {
    fun store(slot: Int, objectIds: Set<Long>, defaultName: String): SelectionGroupsState {
        require(slot in 1..9) { "Selection group slot must be 1..9, got $slot" }
        val existingName = groups[slot]?.name ?: defaultName
        return copy(
            groups = groups + (slot to SelectionGroup(slot, existingName, objectIds)),
            activeSlot = slot,
        )
    }

    fun rename(slot: Int, name: String): SelectionGroupsState {
        val current = groups[slot] ?: return this
        return copy(groups = groups + (slot to current.copy(name = name)))
    }

    fun recall(slot: Int): Pair<SelectionGroupsState, Set<Long>?> {
        val group = groups[slot] ?: return this to null
        return copy(activeSlot = slot) to group.objectIds
    }
}

/**
 * 50-step selection Back/Forward navigation stack independent of the document undo stack.
 */
data class SelectionHistory(val entries: List<Set<Long>> = listOf(emptySet()), val cursor: Int = 0) {
    val canGoBack: Boolean get() = cursor > 0
    val canGoForward: Boolean get() = cursor < entries.lastIndex
    val current: Set<Long> get() = entries[cursor]

    fun record(selection: Set<Long>): SelectionHistory {
        if (selection == current) return this
        val truncated = entries.subList(0, cursor + 1) + listOf(selection)
        val trimmed = if (truncated.size > MAX_ENTRIES) truncated.drop(truncated.size - MAX_ENTRIES) else truncated
        return SelectionHistory(entries = trimmed, cursor = trimmed.lastIndex)
    }

    fun back(): SelectionHistory = if (canGoBack) copy(cursor = cursor - 1) else this

    fun forward(): SelectionHistory = if (canGoForward) copy(cursor = cursor + 1) else this

    companion object {
        const val MAX_ENTRIES: Int = 50
    }
}

enum class EscapeAction {
    ClosePopup,
    RevertField,
    DismissQuestion,
    CancelTool,
    ClearSelection,
    ExitIsolation,
    StepUpContext,
    None,
}

data class EscapeContext(
    val hasPopup: Boolean = false,
    val hasFocusedField: Boolean = false,
    val hasHeadsUpQuestion: Boolean = false,
    val hasOpenTool: Boolean = false,
    val hasSelection: Boolean = false,
    val isIsolated: Boolean = false,
    val editContext: EditContext = EditContext.Scene,
)

/**
 * Strict 7-level Escape stack: exactly one level is dismissed per press.
 */
object EscapeResolver {
    fun nextAction(context: EscapeContext): EscapeAction = when {
        context.hasPopup -> EscapeAction.ClosePopup
        context.hasFocusedField -> EscapeAction.RevertField
        context.hasHeadsUpQuestion -> EscapeAction.DismissQuestion
        context.hasOpenTool -> EscapeAction.CancelTool
        context.hasSelection -> EscapeAction.ClearSelection
        context.isIsolated -> EscapeAction.ExitIsolation
        context.editContext != EditContext.Scene -> EscapeAction.StepUpContext
        else -> EscapeAction.None
    }

    fun parentContext(current: EditContext): EditContext = when (current) {
        EditContext.Vertex, EditContext.Edge, EditContext.Face -> EditContext.Object
        EditContext.Sculpt, EditContext.Paint, EditContext.Pose -> EditContext.Object
        EditContext.Object -> EditContext.Scene
        EditContext.Scene -> EditContext.Scene
    }
}
