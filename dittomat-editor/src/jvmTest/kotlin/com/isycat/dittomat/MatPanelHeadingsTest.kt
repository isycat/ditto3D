package com.isycat.dittomat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.isycat.compose.ditto.DittoWords
import com.isycat.compose.ditto.PanelArea
import com.isycat.ditto3d.viewport.Ditto3dTheme
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import toolkit.files.FilePath
import java.lang.reflect.Proxy
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val WIDTH = 1200
private const val HEIGHT = 3000

/** Every panel of the material window folds and opens at a press on its heading, which shows its arrow with that. */
@OptIn(ExperimentalTestApi::class)
class MatPanelHeadingsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun document(data: DittoMatData) = DittoMatDocument(
        context = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DocumentContext::class.java)) { _, method, _ ->
            if (method.name == "getScope") scope else null
        } as DocumentContext,
        initialFile = FilePath.of("test.dittomat"),
        isUntitled = true,
        initialData = data,
        inLibrary = false,
    )

    @AfterTest
    fun close() = scope.cancel()

    @Test
    fun withoutLayers() = headings(DittoMatData("Test", emptyList()), listOf(MatPanel.Layers, MatPanel.Material, MatPanel.Properties))

    @Test
    fun ofALayer() = headings(
        DittoMatData("Test", emptyList()),
        listOf(MatPanel.Layers, MatPanel.Material, MatPanel.Surface, MatPanel.Mask, MatPanel.Pattern, MatPanel.Custom),
    ) { addLayer(MatLayerKind.Generator) }

    @Test
    fun ofTheGraph() = headings(graph, listOf(MatPanel.Material, MatPanel.Properties)) { selectedGraphNodeId = null }

    @Test
    fun ofANode() = headings(graph, listOf(MatPanel.Node, MatPanel.Inputs)) {
        addGraphNode(MatGraphNodeKind.entries.first { it.inputs.isNotEmpty() })
    }

    private fun headings(data: DittoMatData, panels: List<MatPanel>, prepare: DittoMatDocument.() -> Unit = {}) {
        val doc = document(data)
        try {
            doc.prepare()
            materialLayout.reset()
            assertEquals(panels.map { it.name }, matPanels(doc).map { it.key })
            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                setContent { Ditto3dTheme { PanelArea(materialLayout.places, matPanels(doc), Modifier.fillMaxSize()) } }
                waitForIdle()
                for (panel in matPanels(doc)) {
                    for (says in listOf(DittoWords().fold, DittoWords().open)) {
                        onNode(hasContentDescription(panel.title) and hasStateDescription(says)).performClick()
                        waitForIdle()
                    }
                }
            }
        } finally {
            doc.close()
        }
    }

    private companion object {
        val graph = DittoMatData("Test", emptyList(), useGraph = true, graph = DittoMatGraphData())
    }
}
