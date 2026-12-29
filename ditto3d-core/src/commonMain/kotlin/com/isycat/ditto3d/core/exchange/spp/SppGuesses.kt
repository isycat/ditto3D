package com.isycat.ditto3d.core.exchange.spp

/** Plain values that stand in for pictures and materials that a project only names. */
internal class SppGuesses {
    private val values = HashMap<Asked, FloatArray>()

    private val patterns = HashMap<SppObject, SppPattern>()

    /** The sources that fill masks, whether they are missing or not. */
    val fills: MutableSet<SppObject> = LinkedHashSet()

    /** Gets everything that is looked for from now on. */
    var asked: MutableSet<Asked>? = null

    /** What takes the place of [source] in [channel], or in a mask if that is null. */
    fun find(source: SppObject, channel: SppChannel?): FloatArray? = Asked(source, channel).let {
        asked?.add(it)
        values[it]
    }

    /** What takes the place of [source] in a mask that is filled with it. */
    fun findPattern(source: SppObject): SppPattern? = patterns[source]?.also { asked?.add(Asked(source, channel = null)) }

    fun setPattern(source: SppObject, pattern: SppPattern?) {
        if (pattern == null) patterns -= source else patterns[source] = pattern
    }

    fun hasPattern(source: SppObject): Boolean = source in patterns

    operator fun get(asked: Asked): FloatArray? = values[asked]

    operator fun set(asked: Asked, value: FloatArray?) {
        if (value == null) values -= asked else values[asked] = value
    }

    data class Asked(val source: SppObject, val channel: SppChannel?)
}
