package com.isycat.ditto3d.editor

/** What the limit needs to know about one set of paint layers. */
internal interface PaintMemoryUse<S> {
    fun bytes(stack: S): Long

    /** Frees what can be computed again. The next use of the set does that, which takes a moment. */
    fun rest(set: PaintSet, stack: S)

    fun limitHistory(stack: S, bytes: Long)
}

/**
 * One memory limit for all the paint in a document. Above it, the sets that were painted longest ago free what can be
 * computed again. The set in use always keeps everything.
 */
internal class PaintMemoryLimit<S>(
    private val stacks: Map<PaintSet, S>,
    private val use: PaintMemoryUse<S>,
    private val limit: Long = paintMemoryLimit,
) {
    /** Sets in the order of their last use. */
    private val recent = LinkedHashSet<PaintSet>()
    private var current: PaintSet? = null

    /** How many sets share the history limit. */
    private var sharing = 1

    /** Call this whenever a set is used. It costs nothing while that is the same one as before. */
    fun touch(set: PaintSet) {
        if (set == current) return
        current = set
        recent -= set
        recent += set
        enforce()
    }

    /** Call this when the set in use may have grown. */
    fun enforce() {
        recent.retainAll(stacks.keys)
        shareHistory()
        if (stacks.size < 2) return
        val sizes = stacks.mapValues { use.bytes(it.value) }
        var total = sizes.values.sum()
        for (set in stacks.keys.filter { it !in recent } + recent) {
            if (total <= limit || set == current) return
            val stack = stacks.getValue(set)
            use.rest(set, stack)
            total += use.bytes(stack) - sizes.getValue(set)
        }
    }

    private fun shareHistory() {
        if (stacks.size == sharing) return
        sharing = stacks.size
        val share = (HISTORY / sharing.coerceAtLeast(1)).coerceAtLeast(LEAST_HISTORY)
        stacks.values.forEach { use.limitHistory(it, share) }
    }

    fun clear() {
        recent.clear()
        current = null
    }

    private companion object {
        const val MIB = 1L shl 20

        /** What all undo histories may hold together, and what each may hold in any case. */
        const val HISTORY = 1024 * MIB
        const val LEAST_HISTORY = 128 * MIB
    }
}
