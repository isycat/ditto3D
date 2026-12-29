package com.isycat.ditto3d.core.painting

import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.exchange.spp.SppReader

/** Reads the projects of another painting program. */
interface PaintingReader {
    /** The endings of its files, in lower case and without a dot. */
    val extensions: List<String>

    /**
     * Reads a project without changing it. [source] stays open for the pictures that are loaded later. [progress] takes
     * how much is done, from 0 to 1. Whoever gets the painting closes it once its pictures are loaded. The coroutine is
     * cancelled when the artist no longer wants the file.
     */
    suspend fun read(source: ProjectSource, name: String, progress: (Float) -> Unit = {}): ImportedPainting
}

/** The file is damaged or not a project of the program. */
class InvalidPainting(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Every reader that the app offers. Opening and importing files, and the lists of file types, follow it. */
object PaintingReaders {
    val all: List<PaintingReader> = listOf(SppReader)

    val extensions: List<String> get() = all.flatMap { it.extensions }

    fun forExtension(extension: String): PaintingReader? = all.firstOrNull { extension.lowercase() in it.extensions }
}
