package com.isycat.dittomat

import com.isycat.compose.ditto.Drop
import com.isycat.ditto3d.kernel.MatGraphNativeEvaluator
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.files.FileStore
import java.lang.reflect.Proxy
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MatGraphEditingTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val doc = DittoMatDocument(
        context = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DocumentContext::class.java)) { _, method, _ ->
            if (method.name == "getScope") scope else null
        } as DocumentContext,
        initialFile = FilePath.of("test.dittomat"),
        isUntitled = true,
        initialData = DittoMatData("Test", emptyList(), useGraph = true, graph = DittoMatGraphData()),
        inLibrary = false,
    )

    @AfterTest
    fun close() {
        doc.close()
        scope.cancel()
    }

    private fun param(id: Int, index: Int) = doc.activeGraph().nodes.first { it.id == id }.params[index]

    /** The common graph tests skip what needs the kernel, so a missing entry point would go unnoticed there. */
    @Test
    fun theDesktopKernelEvaluatesGraphs() = assertTrue(MatGraphNativeEvaluator.isAvailable)

    @Test
    fun anEditMadeWhileTheFileIsWrittenIsNotSaved() {
        val file = FilePath.of("test.dittomat")
        var duringWrite = {}
        val files = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(FileStore::class.java)) { _, method, _ ->
            if (method.name.startsWith("write")) duringWrite()
        } as FileStore
        fun save() = runBlocking {
            val snapshot = doc.snapshot()
            snapshot.write(files, file)
            snapshot.savedAs(file)
        }

        doc.addGraphNode(MatGraphNodeKind.PerlinNoise)
        save()
        assertFalse(doc.dirty)
        duringWrite = { doc.addGraphNode(MatGraphNodeKind.PerlinNoise) }
        save()
        assertTrue(doc.dirty)
        duringWrite = {}
        save()
        assertFalse(doc.dirty)
    }

    @Test
    fun oneDragIsOneUndoStep() {
        doc.addGraphNode(MatGraphNodeKind.PerlinNoise)
        for (scale in 7..12) doc.updateGraphParam(1, 0, scale.toFloat())
        doc.finishEdit()
        for (scale in 13..20) doc.updateGraphParam(1, 0, scale.toFloat())
        for (seed in 2..5) doc.updateGraphParam(1, 1, seed.toFloat())
        doc.finishEdit()
        assertEquals(20f, param(1, 0))

        doc.undo.undo()
        assertEquals(1f, param(1, 1))
        assertEquals(20f, param(1, 0))
        doc.undo.undo()
        assertEquals(12f, param(1, 0))
        doc.undo.undo()
        assertEquals(6f, param(1, 0))
        doc.undo.redo()
        assertEquals(12f, param(1, 0))
    }

    @Test
    fun oneDragOfALayerSettingIsOneUndoStep() {
        doc.addLayer(MatLayerKind.Fill)
        val before = checkNotNull(doc.selectedLayer())
        for (step in 1..5) doc.updateSelectedLayer("roughness") { it.copy(roughness = step / 10f) }
        doc.finishEdit()
        for (step in 6..9) doc.updateSelectedLayer("roughness") { it.copy(roughness = step / 10f) }
        for (step in 1..5) doc.updateSelectedLayer("baseColor") { it.copy(baseR = step / 10f) }
        doc.finishEdit()

        doc.undo.undo()
        assertEquals(before.copy(roughness = 0.9f), doc.selectedLayer())
        doc.undo.undo()
        assertEquals(before.copy(roughness = 0.5f), doc.selectedLayer())
        doc.undo.undo()
        assertEquals(before, doc.selectedLayer())
        doc.undo.redo()
        assertEquals(before.copy(roughness = 0.5f), doc.selectedLayer())
    }

    @Test
    fun editsInsideANestedGraphCanBeUndoneFromOutside() {
        doc.addGraphNode(MatGraphNodeKind.NestedGraph)
        doc.openNestedGraph(1)
        doc.addGraphNode(MatGraphNodeKind.WoodGrain)
        doc.setParamExposed(2, 0, true)
        assertEquals(2, doc.activeGraph().nodes.size)
        assertEquals(listOf(1), doc.openGraphs().map { it.id })

        doc.leaveNestedGraphs(0)
        val exposed = doc.activeGraph().nodes.single().exposedParams.single()
        doc.updateExposedParam(1, exposed, 30f)
        assertEquals(30f, doc.activeGraph().nodes.single().exposedParams.single().value)
        doc.undo.undo()
        assertEquals(10f, doc.activeGraph().nodes.single().exposedParams.single().value)

        doc.openNestedGraph(1)
        doc.undo.undo()
        doc.undo.undo()
        assertEquals(1, doc.activeGraph().nodes.size)
        doc.undo.undo()
        assertEquals(emptyList(), doc.openGraphs(), "The open graph is gone, so its parent shows")
        assertEquals(DittoMatGraphData(), doc.activeGraph())
    }

    @Test
    fun aWireMovedToAnotherInputIsOneUndoStep() {
        doc.addGraphNode(MatGraphNodeKind.PerlinNoise)
        doc.addGraphNode(MatGraphNodeKind.Blend)
        doc.rewireGraph(emptyList(), MatGraphLink(1, MatGraphInput(2, 0)))
        val before = doc.activeGraph()
        doc.rewireGraph(listOf(MatGraphInput(2, 0)), MatGraphLink(1, MatGraphInput(2, 1)))
        assertEquals(listOf(-1, 1), doc.activeGraph().nodes.last().inputs.take(2))
        doc.undo.undo()
        assertEquals(before, doc.activeGraph())

        doc.rewireGraph(emptyList(), MatGraphLink(2, MatGraphInput(MAT_GRAPH_OUTPUT, 3)))
        assertEquals(2, doc.activeGraph().outputs[3])
        doc.rewireGraph(listOf(MatGraphInput(MAT_GRAPH_OUTPUT, 3)), null)
        assertEquals(before, doc.activeGraph())
    }

    @Test
    fun chosenNodesMoveTogetherWithTheResult() {
        repeat(3) { doc.addGraphNode(MatGraphNodeKind.PerlinNoise) }
        val before = doc.activeGraph()
        doc.moveGraphNodes(setOf(1, 3, MAT_GRAPH_OUTPUT), 10f, -4f)
        val after = doc.activeGraph()
        assertEquals(listOf(10f, 0f, 10f), after.nodes.zip(before.nodes) { now, then -> now.x - then.x })
        assertEquals(before.outputY - 4f, after.outputY)
        doc.undo.undo()
        assertEquals(before, doc.activeGraph())
    }

    @Test
    fun layersAreReorderedAroundGroups() {
        fun layer(id: String, vararg children: String) = MatLayer(
            id = id,
            name = id,
            kind = MatLayerKind.Fill,
            children = children.map {
                MatLayer(id = it, name = it, kind = MatLayerKind.Fill)
            },
        )
        // The list shows them from the top: c, group, b, a, base.
        val stack = listOf(layer("base"), layer("group", "a", "b"), layer("c"))
        fun order(id: String, at: String, where: Drop.Where) = stack.reordered(id, Drop(at, where))?.map { it.id }
        assertEquals(listOf("c", "base", "group"), order("c", "base", Drop.Where.After))
        assertEquals(listOf("group", "base", "c"), order("base", "group", Drop.Where.Before))
        assertEquals(
            listOf("base", "c", "group"),
            order("c", "a", Drop.Where.After),
            "Under the last layer of the group is under the group",
        )
        assertEquals(null, order("c", "b", Drop.Where.After), "Between two layers of the group")
        assertEquals(null, order("a", "c", Drop.Where.Before), "Out of the group")
        assertEquals(null, order("group", "a", Drop.Where.After), "Into itself")

        fun inside(id: String, at: String, where: Drop.Where) = stack.reordered(id, Drop(at, where))?.get(1)?.children?.map { it.id }
        assertEquals(listOf("b", "a"), inside("a", "b", Drop.Where.Before))
        assertEquals(listOf("b", "a"), inside("b", "a", Drop.Where.After))
    }

    @Test
    fun loopsAreRefusedAndGraphInputsRunOut() {
        doc.addGraphNode(MatGraphNodeKind.Invert)
        doc.addGraphNode(MatGraphNodeKind.Blur)
        doc.connectGraphInput(2, 0, 1)
        doc.connectGraphInput(1, 0, 2)
        assertEquals(-1, doc.activeGraph().nodes.first().inputs.first())
        doc.addGraphNode(MatGraphNodeKind.NestedGraph)
        doc.openNestedGraph(3)
        repeat(8) { doc.addGraphNode(MatGraphNodeKind.GraphInput) }
        assertEquals(listOf(0, 1, 2, 3, 4), doc.activeGraph().nodes.map { it.inputSlot })
    }

    @Test
    fun presetsKeepConnectionsAndCanBeReplaced() {
        doc.addGraphNode(MatGraphNodeKind.Function)
        doc.addGraphNode(MatGraphNodeKind.PerlinNoise)
        doc.connectGraphInput(1, 0, 2)
        doc.setFormula(1, "a * p1")
        doc.saveNodePreset(doc.activeGraph().nodes.first(), "Scaled")
        doc.setFormula(1, "a + p1")
        doc.applyNodePreset(1, doc.data.nodePresets.single())
        val node = doc.activeGraph().nodes.first()
        assertEquals("a * p1", node.formula)
        assertEquals(2, node.inputs.first())
        doc.saveNodePreset(node.copy(formula = "b"), "Scaled")
        assertEquals("b", doc.data.nodePresets.single().node.formula)
    }
}
