package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MatGraphCancel
import com.isycat.ditto3d.kernel.MatGraphMeshMap
import com.isycat.ditto3d.kernel.MatGraphOp
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val SIZE = 32

class MatGraphNestingTest {
    private val hasKernel = nativeMatGraphStats() != null

    private fun pixels(textures: PbrTextureSet) = assertNotNull(textures.baseColor).pixels

    private fun pixels(graph: DittoMatGraphData) = pixels(DittoMatGraphEvaluator.evaluate(graph, SIZE))

    private fun code(formula: String, vararg values: Float) =
        assertIs<MatFormulaResult.Program>(compileMatFormula(formula, values.toList())).code

    @Test
    fun formulasFollowTheUsualOrderOfOperations() {
        assertContentEquals(
            floatArrayOf(2f, 1f, 2f, 2f, 2f, 3f, MatGraphOp.MULTIPLY, MatGraphOp.ADD),
            code("1 + 2 * 3"),
        )
        assertContentEquals(code("0 - (2 ^ 2)"), code("-2^2"))
        assertContentEquals(code("(8 - 4) - 2"), code("8 - 4 - 2"))
        assertContentEquals(floatArrayOf(0f, 1f, 3f, 1f, 2f), code("b.b"))
        assertContentEquals(code("0.25 * 2"), code("P1 * p2", 0.25f, 2f))
    }

    @Test
    fun invalidFormulasSayWhereReadingStopped() {
        for ((formula, position) in listOf("" to 0, "a +" to 3, "a b" to 2, "wave(a)" to 0, "min(a)" to 5, "1.2.3" to 0, "a.x" to 2)) {
            assertEquals(MatFormulaResult.Invalid(position), compileMatFormula(formula, emptyList()), formula)
        }
        val deep = "(1+".repeat(40) + "1" + ")".repeat(40)
        assertIs<MatFormulaResult.Invalid>(compileMatFormula(deep, emptyList()), "The kernel cannot hold this many values")
    }

    /** A nested graph that mixes its input with noise and exposes the noise scale. */
    private fun nested(): DittoMatGraphData {
        val (withInput, input) = DittoMatGraphData().addNode(MatGraphNodeKind.GraphInput, 0f, 0f)
        val (withNoise, noise) = withInput.addNode(MatGraphNodeKind.PerlinNoise, 0f, 0f)
        val (withBlend, blend) = withNoise.addNode(MatGraphNodeKind.Blend, 0f, 0f)
        return withBlend
            .updateNode(noise) { it.copy(name = "Grime", exposed = listOf(0)) }
            .updateNode(blend) { it.withInput(0, input).withInput(1, noise).withParam(1, 0.5f) }
            .withOutput(0, blend)
    }

    private fun outer(inner: DittoMatGraphData): DittoMatGraphData {
        val (withColor, color) = DittoMatGraphData().addNode(MatGraphNodeKind.UniformColor, 0f, 0f)
        val (withNested, nested) = withColor.addNode(MatGraphNodeKind.NestedGraph, 0f, 0f)
        return withNested.updateNode(nested) { it.copy(graph = inner).withInput(0, color) }.withOutput(0, nested)
    }

    @Test
    fun aNestedGraphLooksLikeItsContents() {
        val (withColor, color) = DittoMatGraphData().addNode(MatGraphNodeKind.UniformColor, 0f, 0f)
        val (withNoise, noise) = withColor.addNode(MatGraphNodeKind.PerlinNoise, 0f, 0f)
        val (withBlend, blend) = withNoise.addNode(MatGraphNodeKind.Blend, 0f, 0f)
        val flat = withBlend.updateNode(blend) { it.withInput(0, color).withInput(1, noise).withParam(1, 0.5f) }.withOutput(0, blend)
        assertContentEquals(pixels(flat), pixels(outer(nested())))
    }

    @Test
    fun nestedGraphsSurviveSavingWithTheirFormulasAndPresets() {
        val material = DittoMatData(
            name = "Nested",
            layers = emptyList(),
            useGraph = true,
            graph = outer(nested()),
            nodePresets = listOf(
                MatNodePreset("Fine", MatGraphNode.defaultFor(0, MatGraphNodeKind.Function, 0f, 0f).copy(formula = "a * p1")),
            ),
        )
        assertEquals(material, DittoMatData.fromJson(material.toJson()))
    }

    @Test
    fun exposedParametersAndInputsAppearOutside() {
        val node = outer(nested()).nodes.single { it.kind == MatGraphNodeKind.NestedGraph }
        assertEquals(listOf(MatGraphSocket(0, "Input 1")), node.sockets)
        val param = node.exposedParams.single()
        assertEquals("Grime scale", param.label)
        assertEquals(6f, param.value)
    }

    @Test
    fun pathsEndWhereTheirGraphWasRemoved() {
        val graph = outer(outer(nested()))
        val path = listOf(2, 2)
        assertEquals(path, graph.validPath(path))
        assertEquals(nested(), graph.graphAt(path))
        val edited = graph.withGraphAt(path, DittoMatGraphData())
        assertEquals(DittoMatGraphData(), edited.graphAt(path))
        assertEquals(listOf(2), edited.withGraphAt(listOf(2), DittoMatGraphData()).validPath(path))
    }

    @Test
    fun connectionsThatWouldFormALoopAreFound() {
        val graph = nested()
        val (input, noise, blend) = graph.nodes.map { it.id }
        assertTrue(graph.dependsOn(blend, input))
        assertTrue(graph.dependsOn(noise, noise))
        assertFalse(graph.dependsOn(input, blend))
        // A file can still contain one.
        pixels(graph.updateNode(noise) { it.withInput(0, blend) })
    }

    @Test
    fun formulasReachTheKernel() {
        if (!hasKernel) return
        val (withColor, color) = DittoMatGraphData().addNode(MatGraphNodeKind.UniformColor, 0f, 0f)
        val (graph, function) = withColor.addNode(MatGraphNodeKind.Function, 0f, 0f)
        fun shade(formula: String) = pixels(
            graph.updateNode(function) { it.withInput(0, color).copy(formula = formula) }.withOutput(0, function),
        ).toSet()
        assertEquals(setOf(0xFFFFFFFF.toInt()), shade("a * 2"))
        assertEquals(setOf(0xFF000000.toInt()), shade("smoothstep(0.6, 0.9, a)"))
        assertEquals(setOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt()), shade("step(0.5, u)"))
        assertEquals(setOf(0xFF000000.toInt()), shade("not a formula"))
    }

    @Test
    fun meshMapsReachTheirNodes() {
        if (!hasKernel) return
        val (graph, map) = DittoMatGraphData().addNode(MatGraphNodeKind.MeshMap, 0f, 0f)
        val white = MatGraphMeshMap(0, 1, 1, FloatArray(4) { 1f })
        val textures = DittoMatGraphEvaluator.evaluate(graph.withOutput(0, map), SIZE, listOf(white))
        assertEquals(setOf(0xFFFFFFFF.toInt()), pixels(textures).toSet())
    }

    @Test
    fun aCancelledEvaluationComputesNothing() {
        if (!hasKernel) return
        DittoMatGraphEvaluator.clearCache()
        DittoMatGraphEvaluator.stats(reset = true)
        val cancel = MatGraphCancel().apply { cancel() }
        DittoMatGraphEvaluator.evaluate(outer(nested()), SIZE, cancel = cancel)
        assertEquals(0L, DittoMatGraphEvaluator.stats(reset = true).nodesEvaluated)
    }
}
