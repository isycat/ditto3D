@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.localtime
import platform.posix.mktime
import platform.posix.strftime
import platform.posix.time
import platform.posix.time_tVar
import platform.posix.tm

private const val TEXT_BYTES = 32
private const val FIRST_YEAR = 1900
private val DATE_AND_TIME = Regex("""(\d{4})-(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d)""")

/** The local time now, as `2026-12-28 21:41:18`. */
internal fun localTime(): String = memScoped {
    val now = alloc<time_tVar>().apply { value = time(null) }
    val text = allocArray<ByteVar>(TEXT_BYTES)
    strftime(text, TEXT_BYTES.convert(), "%Y-%m-%d %H:%M:%S", localtime(now.ptr))
    text.toKString()
}

/** The local time now, as `21:41:18`. */
internal fun clock(): String = localTime().substringAfter(' ')

/** The seconds since 1970 of a local time that is written like [localTime]. */
internal fun secondsOf(localTime: String): Long? {
    val parts = DATE_AND_TIME.matchEntire(localTime)?.groupValues?.drop(1)?.map { it.toInt() } ?: return null
    return memScoped {
        val time = alloc<tm>().apply {
            tm_year = parts[0] - FIRST_YEAR
            tm_mon = parts[1] - 1
            tm_mday = parts[2]
            tm_hour = parts[3]
            tm_min = parts[4]
            tm_sec = parts[5]
            // Whether it was daylight saving time follows from the date.
            tm_isdst = -1
        }
        mktime(time.ptr).convert<Long>().takeIf { it >= 0 }
    }
}
