package com.isycat.ditto3d.editor

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FluentLocaleParityTest {
    @Test
    fun frenchFluentBundleDefinesEveryEnglishKeyWithZeroDrift() {
        val fluentRoot = locateFluentRoot()
        val enKeys = parseKeys(fluentRoot.resolve("en/ditto3d.ftl"))
        val frKeys = parseKeys(fluentRoot.resolve("fr/ditto3d.ftl"))

        assertTrue(enKeys.isNotEmpty(), "Expected English Fluent keys")
        val missingInFr = enKeys - frKeys
        val extraInFr = frKeys - enKeys
        assertEquals(emptySet(), missingInFr, "French bundle is missing keys: $missingInFr")
        assertEquals(emptySet(), extraInFr, "French bundle has stale keys not in English: $extraInFr")
    }

    private fun locateFluentRoot(): Path {
        val candidates = listOf(
            Path.of("src/commonMain/fluent"),
            Path.of("ditto3d-editor/src/commonMain/fluent"),
        )
        return candidates.firstOrNull { Files.isRegularFile(it.resolve("en/ditto3d.ftl")) }
            ?: error("Could not locate ditto3d-editor Fluent bundles from ${Path.of("").toAbsolutePath()}")
    }

    private fun parseKeys(file: Path): Set<String> = Files.readAllLines(file)
        .asSequence()
        .mapNotNull { KEY_REGEX.matchEntire(it)?.groupValues?.get(1) }
        .toSet()

    private companion object {
        val KEY_REGEX = Regex("""^([a-zA-Z0-9_-]+)\s*=.*$""")
    }
}
