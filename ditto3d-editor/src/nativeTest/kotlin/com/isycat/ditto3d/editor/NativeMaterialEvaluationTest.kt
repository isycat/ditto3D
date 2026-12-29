package com.isycat.ditto3d.editor

import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull

private const val THREADS = 4
private const val ROUNDS = 40
private const val MATERIALS = 12
private const val SIZE = 64

class NativeMaterialEvaluationTest {
    private fun material(i: Int) = DittoMatData(
        name = "Material $i",
        layers = listOf(MatLayer(id = "base", name = "Base", kind = MatLayerKind.Fill, baseR = i / MATERIALS.toFloat(), roughness = 0.4f)),
    )

    private fun pixels(i: Int): IntArray = assertNotNull(DittoMatEvaluator.evaluate(material(i), size = SIZE).baseColor).pixels

    /** The preview of a material and the fills that link to it evaluate at the same time. */
    @Test
    fun materialsEvaluatedAtOnceComeOutRight() = runBlocking {
        val expected = List(MATERIALS) { pixels(it) }
        List(THREADS) { thread ->
            async(Dispatchers.Default) {
                repeat(ROUNDS) { round ->
                    val i = (thread * 5 + round) % MATERIALS
                    assertContentEquals(expected[i], pixels(i))
                    if (round % MATERIALS == 0) DittoMatEvaluator.clearCache()
                }
            }
        }.awaitAll()
        Unit
    }
}
