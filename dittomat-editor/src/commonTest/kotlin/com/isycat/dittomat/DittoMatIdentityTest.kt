package com.isycat.dittomat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotEquals

class DittoMatIdentityTest {
    private val clay = DittoMatData.defaultPresets().first()

    @Test
    fun idsSurviveSavingAndRenaming() {
        assertEquals(clay, DittoMatData.fromJson(clay.toJson()))
        assertEquals(clay.id, DittoMatData.fromJson(clay.copy(name = "Renamed").toJson()).id)
        assertNotEquals(clay.id, clay.independentCopy().id)
        val presets = DittoMatData.defaultPresets()
        assertEquals(presets.size, presets.map { it.id }.toSet().size)
        assertEquals(presets, DittoMatData.defaultPresets())
    }

    @Test
    fun anOlderFileGetsTheSameIdEachTimeItOpens() {
        val text = """{"name":"Old","layers":[]}"""
        assertEquals(DittoMatData.fromJson(text), DittoMatData.fromJson(text))
        assertNotEquals(DittoMatData.fromJson(text).id, DittoMatData.fromJson(text.replace("Old", "Other")).id)
    }

    @Test
    fun newerAndBrokenFilesAreRefused() {
        assertFails { DittoMatData.fromJson(clay.copy(version = DittoMatData.CURRENT_VERSION + 1).toJson()) }
        assertFails { DittoMatData.fromJson("{}") }
    }
}
