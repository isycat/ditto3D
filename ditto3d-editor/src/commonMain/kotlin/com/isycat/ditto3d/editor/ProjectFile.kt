package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ByteArraySource
import com.isycat.ditto3d.core.ProjectSource
import toolkit.files.FilePath
import toolkit.files.FileStore

/** Larger projects are written straight from the kernel's memory, without a copy of the whole file. */
private const val WRITE_AT_ONCE = 256L shl 20

/** The most of a project that is copied at a time. */
internal const val PROJECT_CHUNK = 16 shl 20

/** A part of a project file that is about to be written. */
internal interface ProjectPiece {
    val size: Long
    fun copyInto(target: ByteArray, targetOffset: Int, from: Long, count: Int)
    fun free() = Unit
}

internal class BytesPiece(private val bytes: ByteArray) : ProjectPiece {
    override val size: Long get() = bytes.size.toLong()

    override fun copyInto(target: ByteArray, targetOffset: Int, from: Long, count: Int) {
        bytes.copyInto(target, targetOffset, from.toInt(), from.toInt() + count)
    }
}

/** The paint of a set as it was at one moment. Later strokes don't change it, so it can be packed while they are painted. */
internal interface TakenPaint {
    fun pack(): ProjectPiece
    fun free() = Unit
}

/** Paint that has been packed already. */
internal class PackedPaint(private val piece: ProjectPiece) : TakenPaint {
    override fun pack(): ProjectPiece = piece
}

/** What the kernel gives of a project. */
internal class KernelProject(val scene: ProjectPiece, val paint: Map<PaintSet, TakenPaint>)

/** A project as it goes to its file: [pieces] one after the other. */
internal class ProjectFile(private val pieces: List<ProjectPiece>) {
    val size: Long get() = pieces.sumOf { it.size }

    fun toByteArray(): ByteArray {
        check(size <= Int.MAX_VALUE) { "The project is too large" }
        val out = ByteArray(size.toInt())
        var offset = 0
        for (piece in pieces) {
            piece.copyInto(out, offset, 0L, piece.size.toInt())
            offset += piece.size.toInt()
        }
        return out
    }

    /** The content in arrays that follow each other. The same array comes again each time, with how much of it counts. */
    inline fun forEachChunk(action: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(PROJECT_CHUNK)
        for (piece in pieces) {
            var done = 0L
            while (done < piece.size) {
                val count = minOf(piece.size - done, buffer.size.toLong()).toInt()
                piece.copyInto(buffer, 0, done, count)
                action(buffer, count)
                done += count
            }
        }
    }

    suspend fun write(files: FileStore, file: FilePath, atOnce: Long = WRITE_AT_ONCE) {
        if (size <= atOnce) files.write(file, toByteArray()) else writeInChunks(files, file, this)
    }

    fun free() = pieces.forEach { it.free() }
}

/** Writes a project of any size. The file changes only once all of it has been written next to it. */
internal expect suspend fun writeInChunks(files: FileStore, file: FilePath, project: ProjectFile)

/** A project in a file, of which only what is asked for is read. */
internal class FileSource(private val files: FileStore, private val file: FilePath, override val size: Long) : ProjectSource {
    override suspend fun read(offset: Long, count: Int): ByteArray = files.read(file, offset, count).also {
        check(it.size == count) { "The file ended too early" }
    }
}

internal fun ByteArray.asSource(): ProjectSource = ByteArraySource(this)
