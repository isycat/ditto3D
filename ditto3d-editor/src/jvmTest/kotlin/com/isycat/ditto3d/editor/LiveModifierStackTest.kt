package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveModifierStackTest {
    @Test
    fun allSixteenModifiersEvaluateNonDestructivelyAndRestoreCleanly() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val cube = actor.cube(2f)
            val baseInfo = actor.objectInfo(cube, "Cube")
            assertEquals(12, baseInfo.triangleCount)

            // Every single one of the 16 inspector modifier kinds must attach cleanly via dm_modifier_set_slot.
            for (kind in ObjectModifierKind.entries) {
                val item = ObjectModifierItem(uid = kind.code.toLong(), kind = kind)
                val slot = actor.setModifierSlot(cube, -1, kind.code, enabled = true, params = item.toKernelParams())
                assertEquals(0, slot, "Modifier $kind must attach at slot 0")
                val info = actor.objectInfo(cube, "Cube")
                assertTrue(info.triangleCount > 0, "Modifier $kind must produce valid live triangles")
                assertTrue(actor.removeModifier(cube, 0), "Modifier $kind must remove cleanly")
            }

            val restored = actor.objectInfo(cube, "Cube")
            assertEquals(12, restored.triangleCount, "Removing all modifiers must restore exact base cube")
        } finally {
            actor.close()
        }
    }

    @Test
    fun liveModifierToggleParameterEditReorderAndSingleApplyWorkNonDestructively() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val cube = actor.cube(2f)
            val sub = ObjectModifierItem(uid = 1L, kind = ObjectModifierKind.Subdivision, subdivLevels = 1)
            val arr = ObjectModifierItem(uid = 2L, kind = ObjectModifierKind.Array, arrayCount = 3, arrayOffsetX = 2.5f)

            assertEquals(0, actor.setModifierSlot(cube, -1, sub.kind.code, true, sub.toKernelParams()))
            val subInfo = actor.objectInfo(cube, "Cube")
            assertTrue(subInfo.triangleCount > 12, "Live Subsurf must multiply triangles: ${subInfo.triangleCount}")

            assertEquals(1, actor.setModifierSlot(cube, -1, arr.kind.code, true, arr.toKernelParams()))
            val arr3Info = actor.objectInfo(cube, "Cube")
            assertEquals(subInfo.triangleCount * 3, arr3Info.triangleCount)
            assertTrue(arr3Info.bounds.max.x > 5f, "Live Array must expand bounds live: ${arr3Info.bounds}")

            // In-place parameter edit updates live count from 3 -> 2 without re-adding.
            val arr2 = arr.copy(arrayCount = 2)
            assertEquals(1, actor.setModifierSlot(cube, 1, arr2.kind.code, true, arr2.toKernelParams()))
            assertEquals(subInfo.triangleCount * 2, actor.objectInfo(cube, "Cube").triangleCount)

            // Reorder + toggle visibility off -> snaps right back to base cube.
            assertTrue(actor.moveModifier(cube, 1, 0))
            assertTrue(actor.setModifierEnabled(cube, 0, false))
            assertTrue(actor.setModifierEnabled(cube, 1, false))
            assertEquals(12, actor.objectInfo(cube, "Cube").triangleCount)

            // Re-enable both, move Subdivision back to slot 0, and Apply ONLY slot 0.
            assertTrue(actor.setModifierEnabled(cube, 0, true))
            assertTrue(actor.setModifierEnabled(cube, 1, true))
            assertTrue(actor.moveModifier(cube, 1, 0))
            val before = actor.history.position(cube)
            actor.applyModifierAt(cube, 0)
            // Array (2 copies) still lives non-destructively on top of the applied Subsurf base!
            assertEquals(subInfo.triangleCount * 2, actor.objectInfo(cube, "Cube").triangleCount)

            // Removing the remaining Array leaves the applied Subsurf base mesh.
            assertTrue(actor.removeModifier(cube, 0))
            assertEquals(subInfo.triangleCount, actor.objectInfo(cube, "Cube").triangleCount)

            // Undoing the single Apply restores the original 12-triangle cube.
            actor.history.seek(cube, before)
            assertEquals(12, actor.objectInfo(cube, "Cube").triangleCount)
        } finally {
            actor.close()
        }
    }
}
