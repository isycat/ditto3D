@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import platform.posix.FILE
import platform.posix.fclose
import platform.posix.fwrite
import toolkit.files.FilePath
import toolkit.files.FileStore

/** Windows has its own function for paths with letters outside its code page. */
internal expect fun openForWriting(path: String): CPointer<FILE>?

internal actual suspend fun writeInChunks(files: FileStore, file: FilePath, project: ProjectFile) {
    val unfinished = FilePath.of(file.text + ".saving")
    var moved = false
    try {
        withContext(Dispatchers.IO) { writeTo(unfinished, project) }
        files.move(unfinished, file)
        moved = true
    } finally {
        if (!moved) withContext(NonCancellable) { runCatching { files.delete(unfinished) } }
    }
}

private fun writeTo(file: FilePath, project: ProjectFile) {
    val out = checkNotNull(openForWriting(file.text)) { "Cannot write to ${file.text}" }
    var complete = false
    try {
        project.forEachChunk { bytes, count ->
            val written = bytes.usePinned { fwrite(it.addressOf(0), 1u.convert(), count.convert(), out) }
            check(written.toLong() == count.toLong()) { "The disk is full" }
        }
        complete = true
    } finally {
        // What was still in memory can fail to reach the disk as well.
        val closed = fclose(out) == 0
        if (complete) check(closed) { "The disk is full" }
    }
}
