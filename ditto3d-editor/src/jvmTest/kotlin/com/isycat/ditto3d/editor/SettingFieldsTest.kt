package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Drop
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingFieldsTest {
    @Test
    fun aStepIsARoundShareOfTheNumber() {
        assertEquals(0.2, stepFor(12.0), TINY)
        assertEquals(1.0, stepFor(50.0), TINY)
        assertEquals(2.0, stepFor(120.0), TINY)
        assertEquals(0.00005, stepFor(0.003), TINY)
        assertEquals(1.0, stepFor(0.0), TINY)
    }

    @Test
    fun aNumberShowsThreeDigits() {
        assertEquals(listOf(0, 1, 2, 5), listOf(120.0, 12.0, 1.2, 0.00123).map(::decimalsFor))
    }

    @Test
    fun thousandsStandApart() {
        assertEquals(listOf("0", "240\u00A0000", "1\u00A0482.6"), listOf(0f, 240000f, 1482.6f).map { groupedDigits(it, decimals = 2) })
    }

    @Test
    fun aDraggedLayerTakesThePlaceItIsLetGoAt() {
        assertEquals(2, landingIndex(0, Drop(2, Drop.Where.After)))
        assertEquals(1, landingIndex(0, Drop(2, Drop.Where.Before)))
        assertEquals(0, landingIndex(2, Drop(0, Drop.Where.Before)))
        assertEquals(1, landingIndex(2, Drop(0, Drop.Where.After)))
    }

    private companion object {
        const val TINY = 1e-9
    }
}
