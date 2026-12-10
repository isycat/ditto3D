package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PenTabletSettingsTest {
    @Test
    fun linearSoftAndFirmCurvesBehaveMonotonically() {
        val linear = PressureCurve.preset(PressureCurvePreset.Linear)
        val soft = PressureCurve.preset(PressureCurvePreset.Soft)
        val firm = PressureCurve.preset(PressureCurvePreset.Firm)
        assertEquals(0.5f, linear.evaluate(0.5f), 0.02f)
        assertTrue(soft.evaluate(0.5f) > linear.evaluate(0.5f), "Soft curve should boost mid-pressure")
        assertTrue(firm.evaluate(0.5f) < linear.evaluate(0.5f), "Firm curve should attenuate mid-pressure")
        assertEquals(0f, linear.evaluate(0f), 1e-4f)
        assertEquals(1f, linear.evaluate(1f), 1e-4f)
    }

    @Test
    fun editingPointsUpdatesCurveAndRespectsMinFloor() {
        val curve = PressureCurve.preset(PressureCurvePreset.Linear).withMovedPoint(1, 0.5f, 0.8f)
        assertEquals(PressureCurvePreset.Custom, curve.preset)
        assertEquals(0.8f, curve.evaluate(0.5f), 0.02f)

        val prefs = PenTabletPreferences(radiusMinRatio = 0.25f, radiusCurve = curve)
        assertEquals(1f, prefs.radiusMultiplier(0.1f, isStylus = false), 1e-4f)
        assertEquals(0.25f, prefs.radiusMultiplier(0f, isStylus = true), 1e-4f)
        assertEquals(1f, prefs.radiusMultiplier(1f, isStylus = true), 1e-4f)
    }
}
