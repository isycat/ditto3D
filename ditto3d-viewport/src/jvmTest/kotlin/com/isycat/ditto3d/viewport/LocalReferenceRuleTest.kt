package com.isycat.ditto3d.viewport

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A reference to a function that is declared inside another one must not be handed to a composable. Kotlin/Native takes two of
 * them for equal even where they hold different values, so Compose keeps the first, which goes on working with what was there
 * then. A lambda is another one each time.
 */
class LocalReferenceRuleTest {
    @Test
    fun composablesAreGivenLambdasForLocalFunctions() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val sources = listOf("ditto3d-viewport", "ditto3d-editor", "dittomat-editor", "ditto3d-program").flatMap { module ->
            File(root, "$module/src").walkTopDown().filter { it.extension == "kt" && "Test" !in it.path }
        }
        val found = sources.flatMap { file -> file.localReferences().map { "${file.name}: $it" } }
        assertEquals(emptyList(), found)
    }

    private fun File.localReferences(): List<String> {
        val text = readText()
        if (COMPOSABLE !in text) return emptyList()
        val local = LOCAL_FUNCTION.findAll(text).map { it.groupValues[1] }.toSet()
        return text.lines().filter { line -> HANDED_ON.findAll(line).any { it.groupValues[1] in local } }.map { it.trim() }
    }

    private companion object {
        const val COMPOSABLE = "import androidx.compose.runtime.Composable"
        val LOCAL_FUNCTION = Regex("""^ {4,}fun (\w+)\(""", RegexOption.MULTILINE)

        /** As a named argument, on a line of its own, or in the call of a composable, whose name starts with a capital letter. */
        val HANDED_ON = Regex("""(?:= |^\s*|\b[A-Z]\w*\([^()]*)::(\w+)""")
    }
}
