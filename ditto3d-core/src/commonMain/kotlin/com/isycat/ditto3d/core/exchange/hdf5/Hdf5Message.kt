package com.isycat.ditto3d.core.exchange.hdf5

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.take
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unreadable

/** One entry in the description of a group or dataset. */
internal class Hdf5Message(val type: Int, private val shared: Boolean, private val body: ByteArray) {
    fun reader(): ByteReader {
        if (shared) unreadable("The file shares descriptions between its entries, which can't be read")
        return ByteReader(body)
    }

    companion object {
        const val DATASPACE = 0x01
        const val LINK_INFO = 0x02
        const val DATATYPE = 0x03
        const val LINK = 0x06
        const val LAYOUT = 0x08
        const val FILTERS = 0x0B
        const val CONTINUATION = 0x10
        const val SYMBOL_TABLE = 0x11
    }
}

private const val SIGNATURE_SIZE = 4
private const val CHECKSUM_SIZE = 4
private const val SHARED_FLAG = 0x02

/** More than any header has, so that a damaged file whose parts refer to each other in a circle comes to an end. */
private const val MAX_BLOCKS = 4_096

private class HeaderBlock(val address: Long, val length: Long)

/** How the messages of one header are written: [compact] is the newer form, which can also number them. */
private class MessageForm(val compact: Boolean, val numbered: Boolean)

/** Reads all messages of the group or dataset at [address]. */
internal suspend fun readMessages(source: Hdf5Source, address: Long): List<Hdf5Message> {
    val start = source.structureUpTo(address, SIGNATURE_SIZE + 1)
    val signed = start.remaining >= SIGNATURE_SIZE && start.text(SIGNATURE_SIZE) == "OHDR"
    val messages = ArrayList<Hdf5Message>()
    val blocks = ArrayDeque<HeaderBlock>()
    val form = if (signed) {
        val header = readSignedHeader(source, address)
        blocks += header.second
        header.first
    } else {
        blocks += readPlainHeader(source, address)
        MessageForm(compact = false, numbered = false)
    }
    var read = 0
    while (blocks.isNotEmpty()) {
        if (++read > MAX_BLOCKS) unreadable("The description of an entry is endless")
        val block = blocks.removeFirst()
        if (block.length > source.size) unreadable("The description of an entry is larger than the file")
        val reader = source.structure(block.address, block.length.toInt())
        readBlock(reader, form) { message ->
            if (message.type == Hdf5Message.CONTINUATION) {
                blocks += continuation(source, message, form)
            } else {
                messages += message
            }
        }
    }
    return messages
}

private suspend fun readPlainHeader(source: Hdf5Source, address: Long): HeaderBlock {
    val prefixSize = 16
    val prefix = source.structure(address, prefixSize)
    if (prefix.u8() != 1) unreadable("The description of an entry has an unknown version")
    val countAndReferences = 7
    prefix.skip(countAndReferences)
    return HeaderBlock(address + prefixSize, prefix.u32())
}

private suspend fun readSignedHeader(source: Hdf5Source, address: Long): Pair<MessageForm, HeaderBlock> {
    val longestPrefix = 34
    val prefix = source.structureUpTo(address, longestPrefix)
    prefix.skip(SIGNATURE_SIZE)
    val newestVersion = 2
    if (prefix.u8() != newestVersion) unreadable("The description of an entry has an unknown version")
    val flags = prefix.u8()
    val timesFlag = 0x20
    val timesSize = 16
    val limitsFlag = 0x10
    val limitsSize = 4
    val numberedFlag = 0x04
    val sizeMask = 0x03
    if (flags and timesFlag != 0) prefix.skip(timesSize)
    if (flags and limitsFlag != 0) prefix.skip(limitsSize)
    val length = prefix.number(1 shl (flags and sizeMask))
    return MessageForm(compact = true, numbered = flags and numberedFlag != 0) to HeaderBlock(address + prefix.position, length)
}

private fun continuation(source: Hdf5Source, message: Hdf5Message, form: MessageForm): HeaderBlock {
    val reader = message.reader()
    val address = source.address(reader)
    val length = source.length(reader)
    return if (form.compact) {
        HeaderBlock(address + SIGNATURE_SIZE, length - SIGNATURE_SIZE - CHECKSUM_SIZE)
    } else {
        HeaderBlock(address, length)
    }
}

private fun readBlock(reader: ByteReader, form: MessageForm, found: (Hdf5Message) -> Unit) {
    val plainPrefix = 8
    val reserved = 3
    val prefixSize = if (!form.compact) {
        plainPrefix
    } else if (form.numbered) {
        SIGNATURE_SIZE + Short.SIZE_BYTES
    } else {
        SIGNATURE_SIZE
    }
    // What is left over is too short for a message and has no meaning.
    while (reader.remaining >= prefixSize) {
        val type = if (form.compact) reader.u8() else reader.u16()
        val size = reader.u16()
        val flags = reader.u8()
        if (!form.compact) reader.skip(reserved)
        if (form.numbered) reader.skip(Short.SIZE_BYTES)
        found(Hdf5Message(type, flags and SHARED_FLAG != 0, reader.take(size)))
    }
}
