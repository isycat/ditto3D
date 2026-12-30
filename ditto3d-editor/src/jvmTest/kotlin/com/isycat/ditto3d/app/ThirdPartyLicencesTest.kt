package com.isycat.ditto3d.app

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** About shows what ditto3D holds that others made, with each licence whole. */
class ThirdPartyLicencesTest {
    private val list = File("../third-party")

    @Test
    fun aboutHasEveryLineOfTheList() = runBlocking {
        val listed = list.resolve("third-party.txt").readLines().filter { it.startsWith("module |") || it.startsWith("part |") }
        val shown = checkNotNull(checkNotNull(buildDitto3dProgram().about).licences)()
        assertEquals(listed.map { it.split("|")[2].trim() }, shown.map { it.name })
        for ((line, licence) in listed zip shown) {
            for (text in line.split("|")[6].trim().split(' ')) {
                assertContains(licence.text, asPacked(list.resolve("licenses/$text").readText()), message = "$text in ${licence.name}")
            }
        }
    }

    private fun asPacked(text: String) = text.replace("\r\n", "\n").replace("\u000c", "").trimEnd()
}
