package com.isycat.ditto3d.core

/** A project file that is read piece by piece, because the paint in it can be larger than an array may be. */
interface ProjectSource {
    val size: Long
    suspend fun read(offset: Long, count: Int): ByteArray
}

class ByteArraySource(private val bytes: ByteArray) : ProjectSource {
    override val size: Long get() = bytes.size.toLong()

    override suspend fun read(offset: Long, count: Int): ByteArray =
        if (offset == 0L && count == bytes.size) bytes else bytes.copyOfRange(offset.toInt(), offset.toInt() + count)
}

/** Reads all of it, up to [length] bytes. */
suspend fun ProjectSource.readAll(length: Long = size): ByteArray {
    require(length <= Int.MAX_VALUE) { "The file is too large" }
    return read(0L, length.toInt())
}
