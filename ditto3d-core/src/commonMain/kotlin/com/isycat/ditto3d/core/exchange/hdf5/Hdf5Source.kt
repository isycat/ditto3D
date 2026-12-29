package com.isycat.ditto3d.core.exchange.hdf5

import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unreadable

/** The address that stands for "nothing here", whatever the size of an address is. */
internal const val NO_ADDRESS = -1L

/** The bytes of an HDF5 file, addressed the way the file does it: from [base], in numbers of [addressSize] and [lengthSize] bytes. */
internal class Hdf5Source(private val file: ProjectSource, val base: Long, val addressSize: Int, val lengthSize: Int) {
    private val pages = LinkedHashMap<Long, ByteArray>()

    val size: Long get() = file.size - base

    /** The structures of a file are small and stand close together, so they are read through a few kept pages. */
    suspend fun structure(address: Long, length: Int): ByteReader {
        checkRange(address, length.toLong())
        val out = ByteArray(length)
        var done = 0
        while (done < length) {
            val at = base + address + done
            val page = page(at / PAGE_SIZE)
            val inPage = (at % PAGE_SIZE).toInt()
            val step = minOf(length - done, page.size - inPage)
            page.copyInto(out, done, inPage, inPage + step)
            done += step
        }
        return ByteReader(out)
    }

    /** As much of a structure as there is, up to [length] bytes, for those that tell their size at their beginning. */
    suspend fun structureUpTo(address: Long, length: Int): ByteReader {
        checkRange(address, 0L)
        return structure(address, minOf(length.toLong(), size - address).toInt())
    }

    suspend fun data(address: Long, length: Int): ByteArray {
        checkRange(address, length.toLong())
        return file.read(base + address, length)
    }

    fun address(reader: ByteReader): Long {
        val value = reader.number(addressSize)
        val none = if (addressSize == Long.SIZE_BYTES) NO_ADDRESS else (1L shl (addressSize * Byte.SIZE_BITS)) - 1
        return if (value == none) NO_ADDRESS else value
    }

    fun length(reader: ByteReader): Long = reader.number(lengthSize)

    private suspend fun page(index: Long): ByteArray {
        val kept = pages.remove(index)
        val start = index * PAGE_SIZE
        val page = kept ?: file.read(start, minOf(PAGE_SIZE, file.size - start).toInt())
        pages[index] = page
        if (pages.size > MAX_PAGES) pages.remove(pages.keys.first())
        return page
    }

    private fun checkRange(address: Long, length: Long) {
        if (address !in 0..size || length !in 0..size - address) unreadable("The file refers to a place outside of it")
    }

    private companion object {
        const val PAGE_SIZE = 16_384L
        const val MAX_PAGES = 64
    }
}

/** Reads the four letters that most structures begin with. */
internal fun ByteReader.expectSignature(signature: String) {
    if (text(signature.length) != signature) unreadable("The file has no $signature where it should be")
}
