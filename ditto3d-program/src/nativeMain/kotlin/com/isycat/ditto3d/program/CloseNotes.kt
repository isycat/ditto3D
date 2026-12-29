package com.isycat.ditto3d.program

/**
 * Tells [told] what asks the program's window to close, as far as the system says it. Called once, on the interface's thread.
 * What the program closes by itself, as from its menu, isn't told.
 */
internal expect fun watchForCloseRequests(told: (String) -> Unit)

/**
 * What the system wrote down about the end of the process [pid] of this program, and about the computer's trouble in the
 * quarter of an hour before. [endedAt] is in seconds since 1970. Empty when it says nothing.
 */
internal expect fun systemNotesOn(pid: Long, endedAt: Long): List<String>
