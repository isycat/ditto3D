package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Measure
import com.isycat.ditto3d.core.LengthUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SceneLengthTest {
    @Test
    fun everyUnitShowsMetresInItsOwnMeasureAndKeepsThemAgain() {
        for (unit in LengthUnit.entries) {
            val length = SceneLength.of(unit)
            assertEquals(unit.suffix, length.measure.symbol)
            assertEquals(unit.metersPerUnit, length.measure.size, 1e-12)
            assertEquals(1.25f, length.kept(length.shown(1.25f)), 1e-6f)
            assertEquals(0.01f, length.kept(length.step), 1e-9f)
        }
    }

    @Test
    fun theSmallestBrushReadsInEveryUnit() {
        val shown = LengthUnit.entries.associateWith { SceneLength.of(it).text(MIN_BRUSH_RADIUS) }
        assertEquals("0.001 cm", shown[LengthUnit.Centimeters])
        assertEquals("0.01 mm", shown[LengthUnit.Millimeters])
        assertEquals("25 cm", SceneLength.of(LengthUnit.Centimeters).text(0.25f))
        for ((unit, text) in shown) assertTrue(text.any { it in '1'..'9' }, "$unit shows $text")
    }

    @Test
    fun centimetresShowAsCentimetres() {
        val length = SceneLength.of(LengthUnit.Centimeters)
        assertEquals(Measure.Centimetres, length.measure)
        assertEquals(35.0, length.shown(0.35f), 1e-4)
        assertEquals(0.02f, length.kept(2.0), 1e-9f)
    }
}
