package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CoreModelTest {
    @Test
    fun numberFormatterEliminatesFloatNoiseAndFormatsUnitsOnce() {
        assertEquals("12", NumberFormatter.decimal(12.0000000002))
        assertEquals("0", NumberFormatter.decimal(-0.0000000001))
        assertEquals("90, -18, 0 mm", NumberFormatter.coordinates(Vec3(0.09f, -0.018f, 0f), LengthUnit.Millimeters))
        assertEquals("45°", NumberFormatter.degrees(45.0000001))
        assertEquals(listOf("0", "999", "-12\u00A0345", "1\u00A0234\u00A0567"), listOf(0, 999, -12345, 1234567).map(NumberFormatter::count))
    }

    @Test
    fun escapeStackDismissesStrictlyOneLevelPerPress() {
        val full = EscapeContext(
            hasPopup = true,
            hasFocusedField = true,
            hasHeadsUpQuestion = true,
            hasOpenTool = true,
            hasSelection = true,
            isIsolated = true,
            editContext = EditContext.Face,
        )
        assertEquals(EscapeAction.ClosePopup, EscapeResolver.nextAction(full))
        assertEquals(EscapeAction.RevertField, EscapeResolver.nextAction(full.copy(hasPopup = false)))
        assertEquals(
            EscapeAction.DismissQuestion,
            EscapeResolver.nextAction(full.copy(hasPopup = false, hasFocusedField = false)),
        )
        assertEquals(
            EscapeAction.CancelTool,
            EscapeResolver.nextAction(full.copy(hasPopup = false, hasFocusedField = false, hasHeadsUpQuestion = false)),
        )
        assertEquals(
            EscapeAction.ClearSelection,
            EscapeResolver.nextAction(
                full.copy(hasPopup = false, hasFocusedField = false, hasHeadsUpQuestion = false, hasOpenTool = false),
            ),
        )
        assertEquals(
            EscapeAction.ExitIsolation,
            EscapeResolver.nextAction(
                full.copy(
                    hasPopup = false,
                    hasFocusedField = false,
                    hasHeadsUpQuestion = false,
                    hasOpenTool = false,
                    hasSelection = false,
                ),
            ),
        )
        assertEquals(
            EscapeAction.StepUpContext,
            EscapeResolver.nextAction(
                full.copy(
                    hasPopup = false,
                    hasFocusedField = false,
                    hasHeadsUpQuestion = false,
                    hasOpenTool = false,
                    hasSelection = false,
                    isIsolated = false,
                ),
            ),
        )
        assertEquals(EditContext.Object, EscapeResolver.parentContext(EditContext.Face))
        assertEquals(EditContext.Scene, EscapeResolver.parentContext(EditContext.Object))
    }

    @Test
    fun selectionGroupsAndHistoryWorkIndependently() {
        val groups = SelectionGroupsState()
            .store(1, setOf(10L, 20L), "Group 1")
            .rename(1, "Body")
        val (_, recalled) = groups.recall(1)
        assertEquals(setOf(10L, 20L), recalled)
        assertEquals("Body", groups.groups[1]?.name)

        var history = SelectionHistory()
        history = history.record(setOf(1L)).record(setOf(2L)).record(setOf(3L))
        assertTrue(history.canGoBack)
        assertFalse(history.canGoForward)
        history = history.back()
        assertEquals(setOf(2L), history.current)
        history = history.forward()
        assertEquals(setOf(3L), history.current)
    }

    @Test
    fun orbitCameraFramesBoundsAndProducesUnitRays() {
        val bounds = BoundingBox(Vec3(-2f, 0f, -2f), Vec3(2f, 4f, 2f))
        val cam = OrbitCamera().frameBounds(bounds)
        assertEquals(Vec3(0f, 2f, 0f), cam.target)
        assertTrue(cam.distance > bounds.radius)

        val ray = cam.screenRay(0.5f, 0.5f, 16f / 9f)
        assertTrue(ray.direction.length() in 0.999f..1.001f)
    }
}
