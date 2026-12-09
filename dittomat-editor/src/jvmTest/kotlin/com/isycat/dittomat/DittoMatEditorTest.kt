package com.isycat.dittomat

import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.ExtensionCommand
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.ShortcutLine
import java.util.ServiceLoader
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DittoMatEditorTest {
    @Test
    fun serviceLoaderDiscoversDittoMatExtensionWithZeroLeakingPanels() {
        val loaded = ServiceLoader.load(EditorExtension::class.java).toList()
        val ext = loaded.firstOrNull { it.id == "com.isycat.dittomat" }
        assertNotNull(ext, "Expected DittoMatExtension via META-INF/services")

        val host = RecordingMatHost()
        ext.install(host)

        assertEquals(1, host.fileTypes.size)
        assertTrue("dittomat" in host.fileTypes.first().extensions)
        assertTrue(host.panels.isEmpty(), "Material editor must not leak empty panels onto Home Page")
        assertTrue(DittoMatBridge::class in host.services)
    }

    @Test
    fun dittoMatJsonRoundTripsAndExtractsSmartGroups() {
        val copper = DittoMatData.defaultPresets().first { it.name == "Brushed Copper" }
        val roundTripped = DittoMatData.fromJson(copper.toJson())
        assertEquals(copper, roundTripped)

        val groupId = copper.layers.first().id
        val extracted = roundTripped.extractSmartGroup(groupId, "Exported Copper")
        assertNotNull(extracted)
        assertEquals("Exported Copper", extracted.name)
        assertEquals(2, extracted.layers.size)
    }

    @Test
    fun evaluatorGeneratesPbrTextureMapsFromLayerStack() {
        val copper = DittoMatData.defaultPresets().first { it.name == "Brushed Copper" }
        val textures = DittoMatEvaluator.evaluate(copper, size = 64)
        assertNotNull(textures.baseColor)
        assertNotNull(textures.aorm)
        assertEquals(64, textures.baseColor!!.width)
        assertEquals(64, textures.aorm!!.height)
    }

    private class RecordingMatHost : EditorExtensionHost {
        val fileTypes = mutableListOf<FileDocumentType>()
        val panels = mutableListOf<EditorPanel<PanelPlace>>()
        val services = mutableSetOf<KClass<*>>()

        override fun command(command: ExtensionCommand) = Unit
        override fun keys(declared: List<toolkit.appshell.keys.KeyDeclaration>) = Unit
        override fun shortcuts(group: String, lines: List<ShortcutLine>) = Unit
        override fun preferences(page: toolkit.appshell.PreferencesPage) = Unit
        override fun files(type: FileDocumentType) {
            fileTypes += type
        }
        override fun panel(panel: EditorPanel<PanelPlace>) {
            panels += panel
        }
        override fun layer(layer: @androidx.compose.runtime.Composable (PanelPlace) -> Unit) = Unit
        override fun barItem(item: @androidx.compose.runtime.Composable () -> Unit) = Unit
        override fun <T : Any> service(type: KClass<T>, make: (DocumentContext) -> T) {
            services += type
        }
    }
}
