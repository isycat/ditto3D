@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import com.isycat.ditto3d.core.substance.SubstanceException
import com.isycat.ditto3d.core.substance.SubstanceException.Reason
import com.isycat.ditto3d.core.substance.SubstanceFile
import com.isycat.ditto3d.core.substance.SubstancePicture
import com.isycat.ditto3d.core.substance.SubstanceSource
import com.isycat.ditto3d.core.substance.Substances
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.getenv
import toolkit.files.FilePath
import toolkit.files.systemFiles
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The real reader, with the file that its own tests use. */
class SubstanceProgramTest {
    private val file = runBlocking { SubstanceFile("patch.sbsar", systemFiles.read(path("SUBSTANCE_FILE"))) }

    @BeforeTest
    fun useReader() {
        Substances.reader = SubstanceProgram(path("SUBSTANCE_READER"))
    }

    @AfterTest
    fun removeReader() {
        Substances.reader = null
    }

    @Test
    fun aGraphTellsItsSettingsAndRendersWithThem() = runBlocking {
        val graph = Substances.describe(file).graphs.single()
        assertEquals("Test patch", graph.label)
        assertEquals(listOf("basecolor", "height", "stamped"), graph.outputs.map { it.id })
        val stamp = SubstancePicture("stamp.png", 2, 1, 1, byteArrayOf(0, -1))
        val source = SubstanceSource(file).with(graph.presets.single()).with(graph.settings.first { it.id == "stamp" }, stamp)
        val steps = ArrayList<Pair<Int, Int>>()
        val pictures = Substances.render(source, 3) { done, all -> steps += done to all }.associateBy { it.output }
        val color = pictures.getValue("basecolor")
        assertEquals(listOf(0f, 0f, 1f, 1f), List(4) { color.value(5, 5, it) })
        val height = pictures.getValue("height")
        assertEquals(1f / 16, height.value(0, 0, 0), 0.001f)
        assertEquals(15f / 16, height.value(7, 0, 0), 0.001f)
        assertEquals(1f, pictures.getValue("stamped").value(7, 7, 0))
        assertEquals(listOf(0 to 3, 1 to 3, 2 to 3), steps)
    }

    @Test
    fun aBrokenFileOrAMissingReaderIsAReason() = runBlocking {
        val broken = SubstanceFile("broken.sbsar", file.bytes.copyOf(file.bytes.size / 2))
        assertEquals(Reason.Unreadable, assertFailsWith<SubstanceException> { Substances.describe(broken) }.reason)
        Substances.reader = SubstanceProgram(path("SUBSTANCE_READER").resolve("missing"))
        assertEquals(Reason.NoReader, assertFailsWith<SubstanceException> { Substances.describe(file) }.reason)
    }

    private fun path(variable: String) = FilePath.of(checkNotNull(getenv(variable)?.toKString()) { "$variable is missing" })
}
