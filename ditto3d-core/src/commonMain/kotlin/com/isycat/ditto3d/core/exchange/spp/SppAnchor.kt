package com.isycat.ditto3d.core.exchange.spp

/** A named place in the steps of a layer or mask, whose look other steps can take as their picture. */
internal class SppAnchor(
    val number: Long,
    /** The steps below it, which make up that look. */
    val actions: List<SppObject>,
    /** What the mask starts as, or null in a layer. */
    val start: Float?,
)

/** What a mask shows before its first step. */
internal val SppObject.maskStart: Float
    get() {
        val isWhite = flag("maskInitial") ?: ((float("maskInitial") ?: int("maskInitial")?.toFloat() ?: 1f) >= 0.5f)
        return if (isWhite) 1f else 0f
    }

/** What a source shows that takes its picture from an [anchor]: the channel [read] there, or a mask if it is null. */
internal class SppAnchored(val anchor: SppAnchor, val read: SppChannel?, private val levels: SppLevels) {
    /** Makes [components] numbers of one pixel of the picture [found] there. Where nothing is painted, there is no picture. */
    fun value(found: SppCanvas, pixel: Int, component: Int, components: Int): Float {
        fun shown(each: Int) = found.values[pixel * found.components + each].let { if (read.hasLevels) levels.of(it, each) else it }
        return when (found.components) {
            1 -> shown(0)
            components -> shown(component)
            else -> (0 until found.components).fold(0f) { sum, each -> sum + shown(each) } / found.components
        }
    }
}

/** All anchors in the layers of a texture set with these [channels]. */
internal class SppAnchors(private val channels: List<SppChannel>, stack: SppObject?) {
    private val anchors = HashMap<Long, SppAnchor>()

    init {
        collect(stack)
    }

    private fun collect(stack: SppObject?) {
        for (layer in stack?.children("items").orEmpty()) {
            collect(layer.child("actions"), start = null)
            collect(layer.child("maskActions"), start = layer.maskStart)
            collect(layer.child("subStack"))
        }
    }

    private fun collect(steps: SppObject?, start: Float?) {
        val actions = steps?.children("items").orEmpty()
        actions.forEachIndexed { i, action ->
            val number = action.long("uid")
            if (action.className == SppNames.ANCHOR && number != null) anchors[number] = SppAnchor(number, actions.take(i), start)
        }
    }

    /** What [source] gives to [channel], or to a mask if that is null. Null if it takes nothing from an anchor of this texture set. */
    fun find(source: SppObject?, channel: SppChannel?): SppAnchored? {
        val reference = source?.takeIf { it.className == SppNames.REFERENCE }?.child("reference")
        val binding = reference?.children("bindings")?.firstOrNull { (it.long("output") ?: 0L) == (channel?.bit ?: 0L) }
        val anchor = anchors[reference?.long("source")]
        if (anchor == null || binding == null) return null
        val read = channels.firstOrNull { it.bit == binding.long("source") }.takeIf { anchor.start == null }
        return if (read == null && anchor.start == null) null else SppAnchored(anchor, read, SppLevels(reference.child("levels")))
    }
}
