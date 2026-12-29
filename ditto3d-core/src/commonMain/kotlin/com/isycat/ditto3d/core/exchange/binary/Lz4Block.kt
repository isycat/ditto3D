package com.isycat.ditto3d.core.exchange.binary

private const val BYTE_MASK = 0xFF
private const val LENGTH_BITS = 4
private const val LENGTH_MASK = 0xF
private const val MIN_MATCH = 4

/** The most that one byte of a block can unpack to. */
private const val MAX_RATIO = 255L

/** Unpacks one raw LZ4 block, without a frame around it, that has to give exactly [unpackedSize] bytes. */
internal fun unpackLz4Block(packed: ByteArray, start: Int, end: Int, unpackedSize: Int): ByteArray {
    val input = ByteReader(packed, start, end)
    if (unpackedSize < 0 || unpackedSize > input.remaining * MAX_RATIO) unreadable("The packed data can't hold $unpackedSize bytes")
    val out = ByteArray(unpackedSize)
    var written = 0
    while (input.remaining > 0) {
        val token = input.u8()
        val literals = lz4Length(input, token shr LENGTH_BITS)
        if (literals > unpackedSize - written) unreadable("The packed data is longer than announced")
        val from = input.skip(literals)
        packed.copyInto(out, written, from, from + literals)
        written += literals
        // The last sequence has no match.
        if (input.remaining == 0) break
        val distance = input.u16()
        val length = lz4Length(input, token and LENGTH_MASK) + MIN_MATCH
        if (distance == 0 || distance > written || length > unpackedSize - written) unreadable("The packed data is damaged")
        copyMatch(out, written, distance, length)
        written += length
    }
    if (written != unpackedSize) unreadable("The packed data is shorter than announced")
    return out
}

private fun lz4Length(input: ByteReader, short: Int): Int {
    if (short < LENGTH_MASK) return short
    var length = short
    do {
        val more = input.u8()
        length += more
        if (length < 0) unreadable("The packed data is damaged")
    } while (more == BYTE_MASK)
    return length
}

/** A match may reach into the bytes that it writes itself, and then repeats them. */
private fun copyMatch(out: ByteArray, at: Int, distance: Int, length: Int) {
    if (distance >= length) {
        out.copyInto(out, at, at - distance, at - distance + length)
        return
    }
    if (distance == 1) {
        out.fill(out[at - 1], at, at + length)
        return
    }
    var done = 0
    while (done < length) {
        val step = minOf(distance + done, length - done)
        out.copyInto(out, at + done, at - distance, at - distance + step)
        done += step
    }
}
