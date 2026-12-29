package com.isycat.ditto3d.core.exchange.hdf5

import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.take
import com.isycat.ditto3d.core.exchange.binary.unreadable

/**
 * Reads files that are packed into an HDF5 container, each as a one-dimensional dataset of bytes. That is a small part of what HDF5 can
 * hold: other datasets, compressed ones and links to other files are refused or left out.
 */
class Hdf5File private constructor(private val source: Hdf5Source, private val root: Long) {
    private val groups = HashMap<Long, Map<String, Long>>()

    /** The names in the group at [path], with "" for the outermost one. Empty if there is no such group. */
    suspend fun list(path: String): List<String> = find(path)?.let { group(it) }?.keys?.toList().orEmpty()

    /** The content of the dataset at [path], or its first [limit] bytes. Null if there is none. */
    suspend fun read(path: String, limit: Int = Int.MAX_VALUE): ByteArray? {
        val messages = readMessages(source, find(path) ?: return null)
        if (messages.none { it.type == Hdf5Message.LAYOUT }) return null
        return readContent(messages, limit)
    }

    private suspend fun find(path: String): Long? {
        var at = root
        for (name in path.split('/')) {
            if (name.isNotEmpty()) at = group(at)[name] ?: return null
        }
        return at
    }

    private suspend fun group(address: Long): Map<String, Long> =
        groups.getOrPut(address) { readLinks(source, readMessages(source, address)).orEmpty() }

    private suspend fun readContent(messages: List<Hdf5Message>, limit: Int): ByteArray {
        val whole = readSize(messages)
        val size = minOf(whole, limit)
        checkIsBytes(messages)
        val layout = messages.first { it.type == Hdf5Message.LAYOUT }.reader()
        val version = layout.u8()
        if (version != KNOWN_LAYOUT) unreadable("The file stores its content in an unknown way ($version)")
        return when (layout.u8()) {
            LAYOUT_COMPACT -> {
                if (layout.u16() != whole) unreadable("The file has content of the wrong size")
                layout.take(size)
            }
            LAYOUT_CONTIGUOUS -> {
                val address = source.address(layout)
                if (address == NO_ADDRESS) ByteArray(size) else source.data(address, size)
            }
            LAYOUT_CHUNKED -> readChunked(layout, size)
            else -> unreadable("The file stores its content in an unknown way")
        }
    }

    private fun readSize(messages: List<Hdf5Message>): Int {
        val space = messages.firstOrNull { it.type == Hdf5Message.DATASPACE }?.reader() ?: unreadable("A dataset has no size")
        val version = space.u8()
        val dimensions = space.u8()
        val reservedInFirst = 6
        space.skip(if (version == 1) reservedInFirst else 2)
        if (dimensions != 1) unreadable("A dataset is not a plain list of bytes")
        val size = source.length(space)
        // Nothing is compressed, so content that is larger than the file is a damaged number.
        if (size < 0 || size > source.size || size > Int.MAX_VALUE) unreadable("A dataset is larger than the file")
        return size.toInt()
    }

    private fun checkIsBytes(messages: List<Hdf5Message>) {
        val type = messages.firstOrNull { it.type == Hdf5Message.DATATYPE }?.reader() ?: unreadable("A dataset has no type")
        val beforeSize = 4
        type.skip(beforeSize)
        if (type.u32() != 1L) unreadable("A dataset is not a plain list of bytes")
        val filters = messages.firstOrNull { it.type == Hdf5Message.FILTERS }?.reader() ?: return
        filters.skip(1)
        if (filters.u8() != 0) unreadable("The file is compressed in a way that can't be read")
    }

    private suspend fun readChunked(layout: ByteReader, size: Int): ByteArray {
        if (layout.u8() != CHUNK_DIMENSIONS) unreadable("A dataset is not a plain list of bytes")
        val tree = source.address(layout)
        val chunkSize = layout.u32()
        if (chunkSize == 0L || size / chunkSize >= MAX_ENTRIES) unreadable("A dataset has chunks of the wrong size")
        val count = ((size + chunkSize - 1) / chunkSize).toInt()
        val places = readChunkPlaces(source, tree, chunkSize, count)
        val out = ByteArray(size)
        for (chunk in 0 until count) {
            if (places[chunk] == NO_ADDRESS) continue
            val at = (chunk * chunkSize).toInt()
            source.data(places[chunk], minOf(chunkSize, (size - at).toLong()).toInt()).copyInto(out, at)
        }
        return out
    }

    companion object {
        private const val SIGNATURE_SIZE = 8
        private const val FIRST_USER_BLOCK = 512L
        private const val KNOWN_LAYOUT = 3
        private const val NEWEST_VERSION = 3
        private const val LAYOUT_COMPACT = 0
        private const val LAYOUT_CONTIGUOUS = 1
        private const val LAYOUT_CHUNKED = 2

        /** The one of the dataset, and one for the bytes of each element. */
        private const val CHUNK_DIMENSIONS = 2
        private val signature = byteArrayOf(0x89.toByte(), 0x48, 0x44, 0x46, 0x0D, 0x0A, 0x1A, 0x0A)

        suspend fun open(file: ProjectSource): Hdf5File {
            val start = findStart(file) ?: unreadable("This is not an HDF5 file")
            val longest = 128L
            val block = ByteReader(file.read(start, minOf(longest, file.size - start).toInt()))
            block.skip(SIGNATURE_SIZE)
            return when (val version = block.u8()) {
                0, 1 -> openOld(file, start, version, block)
                2, NEWEST_VERSION -> openNew(file, start, block)
                else -> unreadable("This is an HDF5 file of an unknown version ($version)")
            }
        }

        /** A file may begin with something else, whose size is then a power of two. */
        private suspend fun findStart(file: ProjectSource): Long? {
            var start = 0L
            while (start + SIGNATURE_SIZE <= file.size) {
                if (file.read(start, SIGNATURE_SIZE).contentEquals(signature)) return start
                start = if (start == 0L) FIRST_USER_BLOCK else start * 2
            }
            return null
        }

        private fun openOld(file: ProjectSource, start: Long, version: Int, block: ByteReader): Hdf5File {
            val otherVersions = 4
            val treeSettings = 9
            val chunkTreeSettings = 4
            block.skip(otherVersions)
            val sizes = readSizes(file, start, block)
            block.skip(treeSettings)
            if (version == 1) block.skip(chunkTreeSettings)
            // The base address, the free space, the end of the file, the driver, and the name of the root.
            val addressesBeforeRoot = 5
            block.skip(addressesBeforeRoot * sizes.addressSize)
            return Hdf5File(sizes, sizes.address(block))
        }

        private fun openNew(file: ProjectSource, start: Long, block: ByteReader): Hdf5File {
            val sizes = readSizes(file, start, block)
            // Flags, the base address, an extension and the end of the file.
            val addressesBeforeRoot = 3
            block.skip(1 + addressesBeforeRoot * sizes.addressSize)
            return Hdf5File(sizes, sizes.address(block))
        }

        private fun readSizes(file: ProjectSource, start: Long, block: ByteReader): Hdf5Source {
            val allowed = listOf(Short.SIZE_BYTES, Int.SIZE_BYTES, Long.SIZE_BYTES)
            val addressSize = block.u8()
            val lengthSize = block.u8()
            if (addressSize !in allowed || lengthSize !in allowed) unreadable("This is an HDF5 file with addresses of an unknown size")
            return Hdf5Source(file, start, addressSize, lengthSize)
        }
    }
}
