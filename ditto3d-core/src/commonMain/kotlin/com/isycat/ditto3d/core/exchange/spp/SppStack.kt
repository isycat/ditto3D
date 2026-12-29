package com.isycat.ditto3d.core.exchange.spp

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Mixes the layers of a texture set in [channels] as they look together. It remembers each layer, as only a few change between two looks. */
internal class SppStack(
    private val place: SppWorkplace,
    private val channels: List<SppChannel>,
    /** Every layer of the project by its number. */
    private val everyLayer: Map<Long, SppObject>,
) {
    private class Drawn<T>(val value: T, val guessed: Set<SppGuesses.Asked>)

    private val tools = SppTools(place, isRough = true)

    // In the order of the layers, so that the result is always the same.
    private val contents = LinkedHashMap<SppObject, Drawn<Map<SppChannel?, SppCanvas>>>()
    private val masks = LinkedHashMap<SppObject, Drawn<SppCanvas?>>()

    /** Where in the stack each layer is used first, also those inside of groups. */
    private val places = HashMap<SppObject, Int>()

    /** The lowest place where something has to be drawn again. */
    private var lowest = 0

    /** How the layers below a place in the stack look together, so that only those from there on have to be mixed again. */
    private class Below(val layers: List<SppObject>, val place: Int, val shown: Map<SppChannel, SppCanvas>)

    private var below: Below? = null

    /** What is missing in the layers that were drawn. */
    val guessed: Set<SppGuesses.Asked> get() = (contents.values + masks.values).flatMapTo(LinkedHashSet()) { it.guessed }

    /** Has the layers drawn again that use a guess for [source]. As that happens several times, their strokes are kept. */
    fun forget(source: SppObject) {
        if (tools.strokes == null) tools.strokes = HashMap()
        for (drawn in listOf(contents, masks)) {
            drawn.entries.removeAll { (layer, found) ->
                found.guessed.any { it.source === source }.also { if (it) lowest = minOf(lowest, places[layer] ?: 0) }
            }
        }
    }

    suspend fun show(layers: List<SppObject>): Map<SppChannel, SppCanvas> {
        val known = below?.takeIf { it.layers === layers && it.place <= lowest }
        below = known
        val start = known?.place ?: 0
        val shown = known?.shown?.mapValues { (_, canvas) -> canvas.copy() } ?: channels.associateWith { bare(it) }
        // Large copies would need too much memory.
        val isKept = place.width * place.height <= MOST_KEPT
        for (at in start..layers.lastIndex) {
            if (isKept && at == lowest && at > start) {
                below = Below(layers, at, shown.mapValues { (_, canvas) -> canvas.copy() })
            }
            add(layers[at], shown, at, depth = 0)
        }
        lowest = layers.size
        return shown
    }

    /** Nothing but what the other program shows below all layers. */
    private fun bare(channel: SppChannel) = canvas(channel).also { canvas ->
        for (pixel in canvas.coverage.indices) canvas.paint(pixel, 1f) { channel.unpainted(it) }
    }

    private fun canvas(channel: SppChannel) = SppCanvas(place.width, place.height, componentsOf(channel))

    /** Puts on a [layer] that is part of the one at [at] in the stack. */
    private suspend fun add(layer: SppObject, onto: Map<SppChannel, SppCanvas>, at: Int, depth: Int) {
        if (layer.flag("enabled") == false || depth > DEEPEST) return
        places[layer] = minOf(at, places[layer] ?: at)
        val mask = drawn(masks, layer) { maskOf(layer) }?.values
        val inside = when (layer.className) {
            SppNames.INSTANCE -> listOfNotNull(everyLayer[layer.long("model") ?: 0L])
            SppNames.GROUP -> layer.child("subStack")?.children("items").orEmpty()
            else -> null
        }
        if (inside == null) {
            val content = drawn(contents, layer) { contentOf(layer) }
            mixEach(onto, content::get, { SppBlending.of(layer, it.bit).onItsOwn(it.bit) }, mask)
            return
        }
        val blendings = channels.associateWith { SppBlending.of(layer, it.bit) }
        val together = onto.mapValues { (channel, canvas) ->
            if (blendings.getValue(channel).code == SppBlending.PASS_THROUGH) canvas.copy() else canvas(channel)
        }
        for (one in inside) add(one, together, at, depth + 1)
        mixEach(onto, together::get, blendings::getValue, mask)
    }

    /** Mixes the channels at the same time, as this is done very often. */
    private suspend fun mixEach(
        onto: Map<SppChannel, SppCanvas>,
        new: (SppChannel) -> SppCanvas?,
        blending: (SppChannel) -> SppBlending,
        mask: FloatArray?,
    ) = coroutineScope {
        for ((channel, canvas) in onto) {
            val above = new(channel) ?: continue
            launch { mix(canvas, above, blending(channel), mask) }
        }
    }

    private fun mix(canvas: SppCanvas, new: SppCanvas, blending: SppBlending, mask: FloatArray?) {
        fun amount(pixel: Int) = blending.opacity * (mask?.get(pixel) ?: 1f)
        when {
            blending.isOff -> Unit
            blending.code == SppBlending.PASS_THROUGH -> canvas.approach(new, ::amount)
            else -> for (pixel in canvas.coverage.indices) {
                canvas.paint(pixel, new.coverage[pixel] * amount(pixel), blending.mode) { new.values[pixel * canvas.components + it] }
            }
        }
    }

    private suspend fun <T> drawn(known: MutableMap<SppObject, Drawn<T>>, layer: SppObject, draw: suspend () -> T): T =
        known.getOrPut(layer) {
            val guessed = LinkedHashSet<SppGuesses.Asked>()
            place.guesses.asked = guessed
            Drawn(draw(), guessed).also { place.guesses.asked = null }
        }.value

    private suspend fun contentOf(layer: SppObject): Map<SppChannel?, SppCanvas> {
        val rendering = SppRendering(layer.child("actions")?.children("items").orEmpty(), channels)
        return SppPainter(place, rendering, channels, tools = tools).paint()
    }

    private suspend fun maskOf(layer: SppObject): SppCanvas? {
        if (layer.flag("maskEnabled") == false) return null
        val rendering = SppRendering(layer.child("maskActions")?.children("items").orEmpty(), listOf(null), layer.maskStart)
        return SppPainter(place, rendering, rendering.channels, tools = tools).paint().getValue(null)
    }

    private companion object {
        /** Damaged files can have a layer inside of itself. */
        const val DEEPEST = 32

        /** In pixels. */
        const val MOST_KEPT = 512 * 512
    }
}
