@file:OptIn(ExperimentalStdlibApi::class)

package com.isycat.ditto3d.core

import kotlin.concurrent.AtomicLong
import kotlin.concurrent.AtomicLongArray

/**
 * The calls into the kernel that hold a scene now. While one runs, nothing else can change or draw that scene, so one that
 * never ends looks like a frozen 3D view.
 */
object SceneWork {
    /** More scenes than anyone works in at once. A call that finds no place is not watched. */
    private const val PLACES = 32
    private val places = AtomicLongArray(PLACES)
    private val started = AtomicLong(0L)

    /** The number of the call that has been running longest, or null when no scene is in use. Every call has its own. */
    fun oldest(): Long? = (0 until PLACES).map { places[it] }.filter { it != 0L }.minOrNull()

    inline fun <T> during(work: () -> T): T {
        val place = begin()
        try {
            return work()
        } finally {
            end(place)
        }
    }

    @PublishedApi
    internal fun begin(): Int {
        val number = started.incrementAndGet()
        return (0 until PLACES).firstOrNull { places.compareAndSet(it, 0L, number) } ?: -1
    }

    @PublishedApi
    internal fun end(place: Int) {
        if (place >= 0) places[place] = 0L
    }
}
