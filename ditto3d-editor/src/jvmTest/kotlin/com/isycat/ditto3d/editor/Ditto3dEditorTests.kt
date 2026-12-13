package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.InterchangePreferencesState
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.ExtensionCommand
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.extension.ModuleContext
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.ShortcutLine
import java.io.File
import java.util.ServiceLoader
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Ditto3dEditorTests {
    @Test
    fun serviceLoaderDiscoversDitto3dExtensionAndInstallsAllContributions() {
        val loaded = ServiceLoader.load(EditorExtension::class.java).toList()
        val ext = loaded.firstOrNull { it.id == "com.isycat.ditto3d" }
        assertTrue(ext != null, "Expected Ditto3dExtension via META-INF/services")

        val host = RecordingHost()
        ext.install(host)

        assertEquals(1, host.fileTypes.size)
        assertEquals(listOf("ditto3d"), host.fileTypes.first().extensions)
        assertEquals(listOf("glb", "gltf", "usd", "usda", "fbx", "obj", "3mf", "stl"), host.fileTypes.first().imports)
        assertTrue(host.panels.isEmpty(), "Ditto3dExtension must not leak empty panels onto the Home Page")
        assertTrue(host.keys.isNotEmpty())
        assertEquals(4, host.preferences.size)
        assertTrue(Ditto3dBridge::class in host.services)
    }

    @Test
    fun standardKeysHaveUniqueIdsAndNoUnintendedCollisionsInSameScope() {
        val decls = com.isycat.ditto3d.core.Ditto3dKeys.declarations
        assertEquals(decls.size, decls.map { it.id }.toSet().size)
        val byScopeAndChord = decls.flatMap { d -> d.defaults.map { chord -> (d.context.id to chord) to d.id } }
        val collisions = byScopeAndChord.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
        assertTrue(collisions.isEmpty(), "Default key collisions in same scope: $collisions")
    }

    @Test
    fun labelsWholeAndPreferencesPagesHaveNonEmptyMetadata() {
        val pages = Ditto3dPreferencesPages.all()
        assertEquals(4, pages.size)
        assertTrue(pages.any { it.id == "ditto3d.pen" })
        assertTrue(pages.any { it.id == "ditto3d.accessibility" })
        for (page in pages) {
            assertTrue(page.title.isNotBlank())
            assertTrue(page.description.isNotBlank())
            assertFalse("…" in page.title || "..." in page.title)
        }
    }

    @Test
    fun terminologyForbidsInternalKernelWordsInAllFluentBundles() {
        val forbidden = listOf(
            "Armature",
            "B-mesh",
            "BMesh",
            "Half-edge",
            "BVH",
            "FFM",
            "AORM",
            "DQS",
            "LBS",
            "Buffer",
            "DirtyRange",
            "VBO",
            "Shader",
            "MemorySegment",
            "NDC",
        )
        val fluentDir = findFluentDir()
        val bundles = fluentDir.walkTopDown().filter { it.isFile && it.extension == "ftl" }.toList()
        assertTrue(bundles.isNotEmpty(), "Expected at least one .ftl bundle in $fluentDir")

        val violations = mutableListOf<String>()
        for (bundle in bundles) {
            val lines = bundle.readLines()
            lines.forEachIndexed { idx, line ->
                val value = line.substringAfter('=', "")
                for (word in forbidden) {
                    if (Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(value)) {
                        violations += "${bundle.name}:${idx + 1} uses forbidden term '$word': $line"
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Terminology violations:\n${violations.joinToString("\n")}")
    }

    @Test
    fun mnemonicsAreUniqueWithinActionGroupsForEveryLocale() {
        val fluentDir = findFluentDir()
        val bundles = fluentDir.walkTopDown().filter { it.isFile && it.extension == "ftl" }.toList()
        assertTrue(bundles.size >= 2, "Expected en plus at least one secondary locale bundle")

        val addKeys = listOf(
            "action-add-cube",
            "action-add-sphere",
            "action-add-cylinder",
            "action-add-torus",
            "action-add-sculpt-grid",
        )

        for (bundle in bundles) {
            val map = bundle.readLines()
                .filter { '=' in it && !it.trimStart().startsWith("#") }
                .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

            val seen = mutableMapOf<Char, String>()
            for (key in addKeys) {
                val value = map[key] ?: error("Missing key $key in ${bundle.name}")
                val amp = value.indexOf('&')
                assertTrue(amp >= 0 && amp + 1 < value.length, "Missing & mnemonic for $key in ${bundle.name}")
                val ch = value[amp + 1].lowercaseChar()
                val prev = seen.put(ch, key)
                assertTrue(prev == null, "Mnemonic collision '&$ch' in ${bundle.name} between $prev and $key")
            }
        }
    }

    @Test
    fun inspectorPlacesControlsStrictlyBeforeReadoutsAndAiDefaultsOff() {
        assertEquals(listOf("controls", "readouts"), InspectorPanel.SECTION_ORDER)
        assertFalse(InterchangePreferencesState().aiFeaturesEnabled)
    }

    private fun findFluentDir(): File {
        var dir = File(System.getProperty("user.dir")).absoluteFile
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile
        }
        return File(dir, "ditto3d-editor/src/commonMain/fluent")
    }

    private class RecordingHost : EditorExtensionHost {
        val fileTypes = mutableListOf<FileDocumentType>()
        val panels = mutableListOf<EditorPanel<PanelPlace>>()
        val keys = mutableListOf<toolkit.appshell.keys.KeyDeclaration>()
        val preferences = mutableListOf<toolkit.appshell.PreferencesPage>()
        val commands = mutableListOf<ExtensionCommand>()
        val services = mutableSetOf<KClass<*>>()

        override fun command(command: ExtensionCommand) {
            commands += command
        }

        override fun keys(declared: List<toolkit.appshell.keys.KeyDeclaration>) {
            this.keys += declared
        }

        override fun shortcuts(group: String, lines: List<ShortcutLine>) = Unit

        override fun preferences(page: toolkit.appshell.PreferencesPage) {
            preferences += page
        }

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
