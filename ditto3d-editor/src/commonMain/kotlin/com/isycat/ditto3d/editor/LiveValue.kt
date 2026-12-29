package com.isycat.ditto3d.editor

/**
 * Settings that a control shows as soon as it is moved, while the edits behind them still wait for the kernel. The undo history
 * must not see them early, so [now] is what the edits that are done have made of them.
 */
internal class LiveValue<V>(private val read: () -> V, private val write: (V) -> Unit) {
    private val waiting = HashSet<Any>()
    private var settled: V? = null

    val now: V get() = settled?.takeIf { waiting.isNotEmpty() } ?: read()

    /** Shows a change whose edit is still to come. [edit] stands for that edit until [done]. */
    fun show(edit: Any, change: (V) -> V) {
        if (waiting.isEmpty()) settled = read()
        waiting += edit
        write(change(read()))
    }

    /** Makes a change that is no edit of its own, such as which panel is folded. */
    fun changeNow(change: (V) -> V) {
        write(change(read()))
        if (waiting.isNotEmpty()) settled = settled?.let(change)
    }

    /** Makes a change for good, from within its edit. */
    fun change(change: (V) -> V) {
        if (waiting.isEmpty()) {
            val before = read()
            val after = change(before)
            if (after != before) write(after)
        } else {
            settled = settled?.let(change)
        }
    }

    /** Nothing more comes for [edit]. After the last one, what shows is what the edits made. */
    fun done(edit: Any) {
        if (!waiting.remove(edit) || waiting.isNotEmpty()) return
        settled?.takeIf { it != read() }?.let(write)
        settled = null
    }
}

/** Makes this map equal to [next], and touches only the entries that differ. */
internal fun <K, V> MutableMap<K, V>.replaceAll(next: Map<K, V>) {
    keys.retainAll(next.keys)
    for ((key, value) in next) if (this[key] != value) this[key] = value
}
