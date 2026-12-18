package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatNativeEvaluator
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.ExtensionCommand
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.ModuleContext
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.ShortcutLine
import java.util.ServiceLoader
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.DurationUnit
import kotlin.time.TimeSource

class DittoMatEditorTest {
    @Test
    fun nativeSixteenCoreDittoMatEvaluatesAndCachesAt512_1024_2048() {
        assertTrue(DittoMatNativeEvaluator.isAvailable, "Expected dittomesh native evaluator on JVM")
        val stack = benchStack()
        val edited = stack.copy(
            layers = stack.layers.dropLast(1) + stack.layers.last().copy(roughness = 0.35f, opacity = 0.55f),
        )
        for (size in listOf(512, 1024, 2048)) {
            verifyResolution(stack, edited, size)
        }
    }

    private fun verifyResolution(stack: DittoMatData, edited: DittoMatData, size: Int) {
        DittoMatEvaluator.clearCache()
        DittoMatEvaluator.stats(reset = true)

        val tCold = TimeSource.Monotonic.markNow()
        val coldTex = DittoMatEvaluator.evaluate(stack, size = size)
        val coldMs = tCold.elapsedNow().toDouble(DurationUnit.MILLISECONDS)
        val sCold = DittoMatEvaluator.stats(reset = true)

        val tHit = TimeSource.Monotonic.markNow()
        val hitTex = DittoMatEvaluator.evaluate(stack, size = size)
        val hitMs = tHit.elapsedNow().toDouble(DurationUnit.MILLISECONDS)
        val sHit = DittoMatEvaluator.stats(reset = true)

        val tEdit = TimeSource.Monotonic.markNow()
        val editTex = DittoMatEvaluator.evaluate(edited, size = size)
        val editMs = tEdit.elapsedNow().toDouble(DurationUnit.MILLISECONDS)
        val sEdit = DittoMatEvaluator.stats(reset = true)

        val refMs = if (size <= 1024) {
            val tRef = TimeSource.Monotonic.markNow()
            DittoMatEvaluator.evaluateReference(stack, size = size)
            tRef.elapsedNow().toDouble(DurationUnit.MILLISECONDS)
        } else {
            -1.0
        }

        println(
            "D3D-31 native size=$size: cold=${"%.2f".format(coldMs)}ms " +
                "hit=${"%.2f".format(hitMs)}ms edit=${"%.2f".format(editMs)}ms " +
                "refKotlin=${if (refMs >= 0) "${"%.2f".format(refMs)}ms" else "skipped"}",
        )
        assertEquals(size, coldTex.baseColor!!.width)
        assertEquals(size, hitTex.baseColor!!.width)
        assertEquals(size, editTex.baseColor!!.width)
        assertEquals(3L, sCold.layersBlended)
        assertEquals(2L, sCold.patternsComputed)
        if (size <= 1024) {
            assertEquals(1L, sHit.cacheHits, "Unchanged eval at $size must hit full cache")
            assertEquals(0L, sHit.layersBlended)
            assertEquals(2L, sEdit.prefixLayersReused, "Top-layer edit at $size must reuse 2 prefix layers")
            assertEquals(1L, sEdit.layersBlended)
            assertEquals(0L, sEdit.patternsComputed, "Scalar edit at $size must reuse Voronoi×Noise pattern")
            assertTrue(coldMs < refMs, "16-core native ($coldMs ms) should beat single-threaded Kotlin ($refMs ms) at $size")
        }
    }

    private fun benchStack(): DittoMatData = DittoMatData(
        name = "Bench Stack",
        layers = listOf(
            MatLayer(id = "l0", name = "Base", kind = MatLayerKind.Fill, baseR = 0.85f, baseG = 0.50f, baseB = 0.36f, metallic = 0.9f),
            MatLayer(
                id = "l1",
                name = "Patina",
                kind = MatLayerKind.Generator,
                opacity = 0.45f,
                height = 0.24f,
                generator = MatGeneratorKind.EdgeWear,
                maskKind = MatMaskKind.Curvature,
                scale = 7f,
            ),
            MatLayer(
                id = "l2",
                name = "Voronoi Grain",
                kind = MatLayerKind.Generator,
                opacity = 0.30f,
                blendMode = MatBlendMode.Multiply,
                roughness = 0.78f,
                height = 0.14f,
                generator = MatGeneratorKind.Voronoi,
                maskKind = MatMaskKind.Noise,
                scale = 9f,
            ),
        ),
    )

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
        override fun <T : Any> service(type: KClass<T>, make: (ModuleContext) -> T) {
            services += type
        }
    }
}
