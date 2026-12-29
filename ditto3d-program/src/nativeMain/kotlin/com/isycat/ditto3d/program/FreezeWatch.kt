package com.isycat.ditto3d.program

/**
 * Finds what stands still. It is asked once a second and counts those looks, not the time: a computer that was asleep
 * didn't freeze.
 */
internal class StandstillCounter(private val limit: Int) {
    private var last: Long? = null
    private var looks = 0

    /** How many looks in a row found the same thing, once they are as many as the limit. 0 before. */
    val stoodFor: Int get() = if (looks >= limit) looks else 0

    /** Looks at [now], which changes while all is well. Null when there is nothing to wait for. */
    fun look(now: Long?): Change {
        val before = stoodFor
        looks = if (now != null && now == last) looks + 1 else 0
        last = now
        return when {
            before == 0 && stoodFor > 0 -> Change.Froze
            before > 0 && stoodFor == 0 -> Change.Thawed(before)
            else -> Change.None
        }
    }

    sealed interface Change {
        data object None : Change
        data object Froze : Change

        /** It goes on after standing still for [looks]. */
        data class Thawed(val looks: Int) : Change
    }
}

/** What can freeze while the rest of the program goes on. */
internal enum class Frozen(val said: String) {
    Interface("The window"),
    Scene("The 3D view and its scene"),
}

/** Watches the parts of the program that can freeze. [look] is called once a second, on a thread of its own. */
internal class FreezeWatch(
    limit: Int,
    private val seen: (Frozen) -> Long?,
    private val froze: (Frozen) -> Unit,
    private val thawed: (Frozen, seconds: Int) -> Unit,
) {
    private val counters = Frozen.entries.associateWith { StandstillCounter(limit) }

    fun look() = counters.forEach { (part, counter) ->
        when (val change = counter.look(seen(part))) {
            StandstillCounter.Change.Froze -> froze(part)
            is StandstillCounter.Change.Thawed -> thawed(part, change.looks)
            StandstillCounter.Change.None -> Unit
        }
    }
}
