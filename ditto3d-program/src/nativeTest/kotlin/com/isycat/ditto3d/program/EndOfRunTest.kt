package com.isycat.ditto3d.program

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** When a run ended, from what its report says. Around that time, the next start looks at what Windows wrote down. */
class EndOfRunTest {
    private val report = "Crash report: the process ended\n\ntime: 2026-12-28 21:17:55 (its last sign of life)\n"

    @Test
    fun aKilledRunEndedAtItsLastSignOfLife() {
        val text = "$report\nWhat the program was doing:\n  last sign of life:\n    2026-12-28 21:41:18\n"
        assertEquals(assertNotNull(secondsOf("2026-12-28 21:41:18")), endIn(text))
    }

    @Test
    fun withoutOneTheReportsOwnTimeCounts() = assertEquals(secondsOf("2026-12-28 21:17:55"), endIn(report))

    @Test
    fun timesAreRightToTheSecond() {
        assertEquals(23 * 60L + 23, assertNotNull(secondsOf("2026-12-28 21:41:18")) - assertNotNull(secondsOf("2026-12-28 21:17:55")))
        assertEquals(localTime().length, "2026-12-28 21:41:18".length)
        assertNull(secondsOf("yesterday"))
    }
}
