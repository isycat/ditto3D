package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.ByteArraySource
import com.isycat.ditto3d.core.exchange.hdf5.Hdf5File
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotEquals

class SppStackTest : SppProjectTest() {
    private fun material(name: String) = thing(
        "DataSourceProcedural",
        "channelTypes" to id(base),
        "opacity" to float(1f),
        "procedural" to one(
            thing("DataProcedural", "urlToSbsRes" to text("resource://shelf/$name/$name?version=${"0".repeat(40)}.sbsar")),
        ),
    )

    @Test
    fun aNewGuessShowsWhereverItIsUsed() = test {
        val names = listOf("first", "second", "third")
        val half = listOf(blending(base, mode = 2, opacity = 0.5f))
        val document = document(set("Body", id, names.map { layer(it, fill(material(it)), blending = half) }))
        val root = checkNotNull(SppObjectReader.read(document).root)
        val layers = checkNotNull(root.children("materials").single().children("stacks").single().child("stack")).children("items")
        val sources = layers.map { checkNotNull(it.child("actions")).children("items").single().children("sources").single() }
        val file = Hdf5File.open(ByteArraySource(project(document)))
        val color = SppChannel(base, Standard.BaseColor)
        val place = SppWorkplace(file, surface = null, SppTexture(0, 4, 4), emptyMap(), SppAnchors(emptyList(), null))

        fun stack() = SppStack(place, listOf(color), emptyMap())
        val stack = stack()
        var before = stack.show(layers).getValue(color).values
        // Up and down the stack, and the lowest one last, which takes away everything that was remembered.
        for ((step, changed) in listOf(1, 2, 2, 1, 0, 2, 0, 1).withIndex()) {
            place.guesses[SppGuesses.Asked(sources[changed], color)] = FloatArray(3) { (step + 1) / 10f }
            stack.forget(sources[changed])
            val shown = stack.show(layers).getValue(color).values
            assertContentEquals(stack().show(layers).getValue(color).values, shown, "Step $step")
            assertNotEquals(before.toList(), shown.toList(), "Step $step")
            before = shown
        }
    }
}
