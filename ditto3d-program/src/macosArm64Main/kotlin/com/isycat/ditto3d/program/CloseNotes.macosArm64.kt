package com.isycat.ditto3d.program

internal actual fun watchForCloseRequests(told: (String) -> Unit) = Unit

internal actual fun systemNotesOn(pid: Long, endedAt: Long): List<String> = emptyList()
