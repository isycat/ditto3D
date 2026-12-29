package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.SixAxis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MotionReaderTest {
    /** Answers each read with the next of [script]: a report, [SILENCE] or [UNPLUGGED], telling [before] first. */
    private class ScriptedDevice(private val script: List<ByteArray>, private val before: (Int) -> Unit = {}) : MotionDevice {
        private var at = 0
        var closed = false
            private set
        override val name = "SpaceMouse Test"
        override val descriptor = ByteArray(0)

        override fun read(report: ByteArray, timeoutMillis: Int): Int {
            before(at)
            val next = script.getOrElse(at++) { UNPLUGGED }
            if (next === UNPLUGGED) return -1
            next.copyInto(report)
            return next.size
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun takesTheNewestOfTheQueuedReportsAndSettlesInASilence() {
        val input = MotionInput()
        val seen = mutableMapOf<Int, Double>()
        val moving = mutableMapOf<Int, Boolean>()
        val device = ScriptedDevice(listOf(push(70), push(350), SILENCE, SILENCE)) { at ->
            seen[at] = input.motion().tx
            moving[at] = input.moving
        }
        MotionReader(input).readFrom(device)

        assertEquals(1.0, seen[3], "the newer of the two queued reports counts")
        assertEquals(true, moving[3])
        assertEquals(false, moving[4], "a silence means the cap was let go")
        assertTrue(device.closed)
    }

    @Test
    fun unpluggingWhilePushedStopsTheFlight() {
        val input = MotionInput()
        var nameWhilePlugged: String? = null
        val device = ScriptedDevice(listOf(push(350), SILENCE)) { nameWhilePlugged = input.device }
        MotionReader(input).readFrom(device)

        assertEquals("SpaceMouse Test", nameWhilePlugged)
        assertNull(input.device)
        assertFalse(input.moving)
        assertEquals(SixAxis.STILL, input.motion())
    }

    private companion object {
        val SILENCE = ByteArray(0)
        val UNPLUGGED = ByteArray(0)

        /** A SpaceMouse's first report with its cap pushed to the right by [tx] of 350. */
        fun push(tx: Int): ByteArray = ByteArray(13).also {
            it[0] = 1
            it[1] = tx.toByte()
            it[2] = (tx shr 8).toByte()
        }
    }
}
