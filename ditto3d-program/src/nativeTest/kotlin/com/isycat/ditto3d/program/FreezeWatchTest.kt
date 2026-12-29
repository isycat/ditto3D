package com.isycat.ditto3d.program

import com.isycat.ditto3d.core.SceneWork
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** When the watch says that something froze, and that it goes on again. */
class FreezeWatchTest {
    private val said = ArrayList<String>()
    private var window = 0L
    private var work: Long? = null
    private val watch = FreezeWatch(
        limit = 3,
        seen = { if (it == Frozen.Interface) window else work },
        froze = { said += "$it froze" },
        thawed = { part, seconds -> said += "$part went on after $seconds" },
    )

    private fun look(times: Int, answers: Boolean = true) = repeat(times) {
        if (answers) window++
        watch.look()
    }

    @Test
    fun nothingIsSaidWhileTheWindowAnswersAndScenesAreUsedInTurn() {
        repeat(20) {
            work = it.toLong()
            look(1)
        }
        work = null
        look(20)
        assertEquals(emptyList(), said.toList())
    }

    @Test
    fun aFreezeIsSaidOnceAndSoIsItsEnd() {
        look(1)
        look(10, answers = false)
        assertEquals(listOf("Interface froze"), said.toList())
        look(5)
        assertEquals(listOf("Interface froze", "Interface went on after 10"), said.toList())
    }

    @Test
    fun oneCallThatHoldsASceneIsAFreezeWhileTheWindowAnswers() {
        work = 7L
        look(10)
        work = 8L
        look(2)
        assertEquals(listOf("Scene froze", "Scene went on after 9"), said.toList())
    }

    @Test
    fun everyCallThatHoldsASceneHasANumberUntilItEnds() {
        assertNull(SceneWork.oldest())
        val first = SceneWork.during {
            val outer = SceneWork.oldest()
            SceneWork.during { assertEquals(outer, SceneWork.oldest()) }
            outer
        }
        assertNull(SceneWork.oldest())
        assertNotEquals(first, SceneWork.during { SceneWork.oldest() })
    }
}
