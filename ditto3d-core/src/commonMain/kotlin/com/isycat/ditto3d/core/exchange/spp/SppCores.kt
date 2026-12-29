package com.isycat.ditto3d.core.exchange.spp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Works on all things at the same time, as far as there are processor cores, and returns the results in the same order. Starting the
 * other cores takes longer than work that [isLittle].
 */
internal suspend fun <T, R> List<T>.onAllCores(isLittle: Boolean = false, work: suspend (T) -> R): List<R> =
    if (isLittle || size == 1) map { work(it) } else coroutineScope { map { async { work(it) } }.awaitAll() }

/** Shares the numbers from 0 to [size] out to all cores. What [work] does for one part must not depend on another. */
internal suspend fun inParts(size: Int, work: (IntRange) -> Unit) {
    if (size <= PART) return work(0 until size)
    withContext(Dispatchers.Default) {
        (0 until size step PART).toList().onAllCores { from -> work(from until minOf(from + PART, size)) }
    }
}

/** Does the [work] for each number from 0 to [size] on its own, on all cores. */
internal suspend inline fun forEachOnAllCores(size: Int, crossinline work: (Int) -> Unit) =
    inParts(size) { part -> for (i in part) work(i) }

/** Divides by 2, 3 and 4, so that no pixel is parted. */
private const val PART = 3 * 16 * 1024
