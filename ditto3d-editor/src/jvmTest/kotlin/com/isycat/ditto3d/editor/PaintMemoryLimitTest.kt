package com.isycat.ditto3d.editor

import kotlin.test.Test
import kotlin.test.assertEquals

class PaintMemoryLimitTest {
    private class Paint(var bytes: Long, var history: Long = 0)

    private val rested = mutableListOf<Long>()
    private val stacks = HashMap<PaintSet, Paint>()
    private val limit = PaintMemoryLimit(
        stacks,
        object : PaintMemoryUse<Paint> {
            override fun bytes(stack: Paint) = stack.bytes

            override fun rest(set: PaintSet, stack: Paint) {
                rested += set.mesh
                stack.bytes = 10
            }

            override fun limitHistory(stack: Paint, bytes: Long) {
                stack.history = bytes
            }
        },
        limit = 250,
    )

    private fun paint(meshId: Long) {
        stacks.getOrPut(PaintSet(meshId)) { Paint(0) }.bytes = 100
        limit.touch(PaintSet(meshId))
    }

    @Test
    fun theObjectsPaintedLongestAgoRestFirst() {
        paint(1)
        paint(2)
        assertEquals(emptyList(), rested)
        paint(1)
        paint(3)
        assertEquals(listOf(2L), rested, "Object 1 was used after object 2")
        stacks.getValue(PaintSet(3)).bytes = 1000
        limit.enforce()
        assertEquals(listOf(2L, 2L, 1L), rested, "The object in use keeps everything")
    }

    @Test
    fun objectsShareOneHistoryLimit() {
        paint(1)
        paint(2)
        assertEquals(setOf(512L shl 20), stacks.values.map { it.history }.toSet())
        (3L..20L).forEach(::paint)
        assertEquals(setOf(128L shl 20), stacks.values.map { it.history }.toSet())
    }
}
