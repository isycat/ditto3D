package com.isycat.ditto3d.editor

/**
 * Pure-Kotlin ZIP + RFC 1951 Inflate reader for `.3mf` archives on Kotlin/Native
 * (supports Stored method 0 and Deflate method 8 with both Fixed and Dynamic Huffman blocks).
 */
internal class NativeZipReader(private val data: ByteArray) {
    private class Entry(val name: String, val method: Int, val compressedSize: Int, val uncompressedSize: Int, val localOffset: Int)

    private val entries: Map<String, Entry> = parseCentralDirectory(data)

    val names: List<String> get() = entries.keys.toList()

    fun readBytes(name: String): ByteArray {
        val entry = entries[name] ?: error("Missing ZIP entry: $name")
        val off = entry.localOffset
        val nameLen = u16(data, off + LOCAL_NAME_LEN_OFF)
        val extraLen = u16(data, off + LOCAL_EXTRA_LEN_OFF)
        val start = off + LOCAL_HEADER_LEN + nameLen + extraLen
        val end = (start + entry.compressedSize).coerceAtMost(data.size)
        return when (entry.method) {
            METHOD_STORED -> data.copyOfRange(start, end)
            METHOD_DEFLATE -> RawInflater(data, start, end, entry.uncompressedSize).inflate()
            else -> error("Unsupported ZIP compression method ${entry.method} for $name")
        }
    }

    private companion object {
        const val EOCD_SIG = 0x06054b50
        const val CD_SIG = 0x02014b50
        const val EOCD_MIN_LEN = 22
        const val EOCD_MAX_SCAN = 65_557
        const val EOCD_COUNT_OFF = 10
        const val EOCD_CD_OFFSET_OFF = 16
        const val CD_METHOD_OFF = 10
        const val CD_COMP_SIZE_OFF = 20
        const val CD_UNCOMP_SIZE_OFF = 24
        const val CD_NAME_LEN_OFF = 28
        const val CD_EXTRA_LEN_OFF = 30
        const val CD_COMMENT_LEN_OFF = 32
        const val CD_LOCAL_OFF = 42
        const val CD_HEADER_LEN = 46
        const val LOCAL_NAME_LEN_OFF = 26
        const val LOCAL_EXTRA_LEN_OFF = 28
        const val LOCAL_HEADER_LEN = 30
        const val METHOD_STORED = 0
        const val METHOD_DEFLATE = 8
        const val BYTE_MASK = 0xFF
        const val SHIFT_8 = 8
        const val SHIFT_16 = 16
        const val SHIFT_24 = 24
        const val BYTE_3_OFF = 3

        fun u16(b: ByteArray, o: Int): Int = (b[o].toInt() and BYTE_MASK) or ((b[o + 1].toInt() and BYTE_MASK) shl SHIFT_8)

        fun u32(b: ByteArray, o: Int): Int = (b[o].toInt() and BYTE_MASK) or
            ((b[o + 1].toInt() and BYTE_MASK) shl SHIFT_8) or
            ((b[o + 2].toInt() and BYTE_MASK) shl SHIFT_16) or
            ((b[o + BYTE_3_OFF].toInt() and BYTE_MASK) shl SHIFT_24)

        fun parseCentralDirectory(b: ByteArray): Map<String, Entry> {
            val minPos = (b.size - EOCD_MAX_SCAN).coerceAtLeast(0)
            var eocd = -1
            for (pos in (b.size - EOCD_MIN_LEN) downTo minPos) {
                if (u32(b, pos) == EOCD_SIG) {
                    eocd = pos
                    break
                }
            }
            if (eocd < 0) return emptyMap()
            val count = u16(b, eocd + EOCD_COUNT_OFF)
            var cursor = u32(b, eocd + EOCD_CD_OFFSET_OFF)
            val result = LinkedHashMap<String, Entry>(count)
            for (i in 0 until count) {
                if (cursor + CD_HEADER_LEN > b.size || u32(b, cursor) != CD_SIG) break
                val method = u16(b, cursor + CD_METHOD_OFF)
                val comp = u32(b, cursor + CD_COMP_SIZE_OFF)
                val uncomp = u32(b, cursor + CD_UNCOMP_SIZE_OFF)
                val nLen = u16(b, cursor + CD_NAME_LEN_OFF)
                val eLen = u16(b, cursor + CD_EXTRA_LEN_OFF)
                val cLen = u16(b, cursor + CD_COMMENT_LEN_OFF)
                val localOff = u32(b, cursor + CD_LOCAL_OFF)
                val name = b.decodeToString(cursor + CD_HEADER_LEN, cursor + CD_HEADER_LEN + nLen)
                if (!name.endsWith("/")) {
                    result[name] = Entry(name, method, comp, uncomp, localOff)
                }
                cursor += CD_HEADER_LEN + nLen + eLen + cLen
            }
            return result
        }
    }
}

private class HuffTree(lengths: IntArray) {
    private val count = IntArray(MAX_BITS + 1)
    private val symbols: IntArray
    private val fastLut = IntArray(FAST_SIZE)

    init {
        for (len in lengths) if (len in 1..MAX_BITS) count[len]++
        val offsets = IntArray(MAX_BITS + 1)
        val nextCode = IntArray(MAX_BITS + 1)
        var sum = 0
        var code = 0
        for (b in 1..MAX_BITS) {
            offsets[b] = sum
            sum += count[b]
            code = (code + count[b - 1]) shl 1
            nextCode[b] = code
        }
        symbols = IntArray(sum)
        for (i in lengths.indices) {
            val len = lengths[i]
            if (len in 1..MAX_BITS) {
                symbols[offsets[len]++] = i
                val c = nextCode[len]++
                if (len <= FAST_BITS) {
                    val rev = reverseBits(c, len)
                    val step = 1 shl len
                    val entry = (i shl LEN_SHIFT) or len
                    var idx = rev
                    while (idx < FAST_SIZE) {
                        fastLut[idx] = entry
                        idx += step
                    }
                }
            }
        }
    }

    fun decode(bits: BitStream): Int {
        bits.ensureBits(FAST_BITS)
        val entry = fastLut[bits.peekBits(FAST_MASK)]
        if (entry != 0) {
            bits.dropBits(entry and LEN_MASK)
            return entry ushr LEN_SHIFT
        }
        var code = 0
        var first = 0
        var index = 0
        for (len in 1..MAX_BITS) {
            code = (code shl 1) or bits.readBit()
            val cnt = count[len]
            if (code - cnt < first) {
                return symbols[index + (code - first)]
            }
            index += cnt
            first = (first + cnt) shl 1
        }
        error("Invalid Huffman code in deflate stream")
    }

    private companion object {
        const val MAX_BITS = 15
        const val FAST_BITS = 9
        const val FAST_SIZE = 1 shl FAST_BITS
        const val FAST_MASK = FAST_SIZE - 1
        const val LEN_SHIFT = 4
        const val LEN_MASK = (1 shl LEN_SHIFT) - 1

        fun reverseBits(value: Int, len: Int): Int {
            var v = value
            var r = 0
            repeat(len) {
                r = (r shl 1) or (v and 1)
                v = v ushr 1
            }
            return r
        }
    }
}

private class BitStream(private val data: ByteArray, private var pos: Int, private val end: Int) {
    private var bitBuf: Long = 0L
    private var bitCount: Int = 0

    fun ensureBits(n: Int) {
        if (bitCount >= n) return
        while (bitCount <= MAX_REFILL_BITS && pos < end) {
            bitBuf = bitBuf or ((data[pos++].toLong() and BYTE_MASK_L) shl bitCount)
            bitCount += BYTE_BITS
        }
    }

    fun peekBits(mask: Int): Int = (bitBuf and mask.toLong()).toInt()

    fun dropBits(n: Int) {
        bitBuf = bitBuf ushr n
        bitCount = if (bitCount >= n) bitCount - n else 0
    }

    fun readBit(): Int {
        if (bitCount == 0) {
            if (pos < end) {
                bitBuf = data[pos++].toLong() and BYTE_MASK_L
                bitCount = BYTE_BITS
            } else {
                return 0
            }
        }
        val b = (bitBuf and 1L).toInt()
        bitBuf = bitBuf ushr 1
        bitCount--
        return b
    }

    fun readBits(n: Int): Int {
        if (n == 0) return 0
        ensureBits(n)
        val v = (bitBuf and ((1L shl n) - 1L)).toInt()
        dropBits(n)
        return v
    }

    fun alignByte() {
        val drop = bitCount and ALIGN_MASK
        bitBuf = bitBuf ushr drop
        bitCount -= drop
    }

    fun readU16Aligned(): Int = readBits(U16_BITS)

    fun copyBytes(dst: ByteArray, dstOff: Int, len: Int) {
        var outIdx = dstOff
        var remaining = len
        while (remaining > 0 && bitCount >= BYTE_BITS) {
            dst[outIdx++] = (bitBuf and BYTE_MASK_L).toByte()
            bitBuf = bitBuf ushr BYTE_BITS
            bitCount -= BYTE_BITS
            remaining--
        }
        if (remaining > 0) {
            val avail = (end - pos).coerceAtLeast(0).coerceAtMost(remaining)
            data.copyInto(dst, outIdx, pos, pos + avail)
            pos += avail
        }
    }

    private companion object {
        const val BYTE_MASK_L = 0xFFL
        const val BYTE_BITS = 8
        const val MAX_REFILL_BITS = 56
        const val ALIGN_MASK = 7
        const val U16_BITS = 16
    }
}

private class RawInflater(data: ByteArray, start: Int, end: Int, expectedSize: Int) {
    private val bits = BitStream(data, start, end)
    private var out = ByteArray(expectedSize.coerceAtLeast(MIN_OUT_CAP))
    private var outLen = 0

    fun inflate(): ByteArray {
        var done = false
        while (!done) {
            done = bits.readBit() != 0
            when (bits.readBits(2)) {
                BLOCK_STORED -> readStoredBlock()
                BLOCK_FIXED -> inflateHuffman(FIXED_LIT_TREE, FIXED_DIST_TREE)
                BLOCK_DYNAMIC -> inflateDynamicBlock()
                else -> error("Reserved deflate block type 3")
            }
        }
        return if (outLen == out.size) out else out.copyOf(outLen)
    }

    private fun ensureCap(extra: Int) {
        val needed = outLen + extra
        if (needed <= out.size) return
        var cap = out.size * 2
        while (cap < needed) cap *= 2
        out = out.copyOf(cap)
    }

    private fun readStoredBlock() {
        bits.alignByte()
        val len = bits.readU16Aligned()
        bits.readU16Aligned()
        ensureCap(len)
        bits.copyBytes(out, outLen, len)
        outLen += len
    }

    private fun inflateDynamicBlock() {
        val hlit = bits.readBits(HLIT_BITS) + HLIT_BASE
        val hdist = bits.readBits(HDIST_BITS) + 1
        val hclen = bits.readBits(HCLEN_BITS) + HCLEN_BASE
        val clLengths = IntArray(CL_ALPHA_SIZE)
        for (i in 0 until hclen) clLengths[CL_ORDER[i]] = bits.readBits(CL_LEN_BITS)
        val clTree = HuffTree(clLengths)
        val lengths = IntArray(hlit + hdist)
        var i = 0
        while (i < lengths.size) {
            val sym = clTree.decode(bits)
            when {
                sym < REPEAT_PREV_SYM -> lengths[i++] = sym
                sym == REPEAT_PREV_SYM -> i = repeatLength(lengths, i, lengths[i - 1], bits.readBits(2) + REPEAT_PREV_BASE)
                sym == REPEAT_ZERO_SHORT -> i = repeatLength(lengths, i, 0, bits.readBits(CL_LEN_BITS) + REPEAT_PREV_BASE)
                sym == REPEAT_ZERO_LONG -> i = repeatLength(lengths, i, 0, bits.readBits(REPEAT_LONG_BITS) + REPEAT_LONG_BASE)
                else -> error("Invalid code-length symbol $sym")
            }
        }
        inflateHuffman(HuffTree(lengths.copyOfRange(0, hlit)), HuffTree(lengths.copyOfRange(hlit, hlit + hdist)))
    }

    private fun repeatLength(dst: IntArray, startIdx: Int, value: Int, count: Int): Int {
        var idx = startIdx
        repeat(count) {
            if (idx < dst.size) dst[idx++] = value
        }
        return idx
    }

    private fun inflateHuffman(litTree: HuffTree, distTree: HuffTree) {
        while (true) {
            val sym = litTree.decode(bits)
            when {
                sym < END_OF_BLOCK -> {
                    ensureCap(1)
                    out[outLen++] = sym.toByte()
                }
                sym == END_OF_BLOCK -> return
                else -> {
                    val lenIdx = sym - LEN_SYM_BASE
                    val length = LEN_BASE[lenIdx] + bits.readBits(LEN_EXTRA[lenIdx])
                    val distIdx = distTree.decode(bits)
                    val dist = DIST_BASE[distIdx] + bits.readBits(DIST_EXTRA[distIdx])
                    copyMatch(dist, length)
                }
            }
        }
    }

    private fun copyMatch(dist: Int, length: Int) {
        ensureCap(length)
        var src = outLen - dist
        if (dist == 1) {
            out.fill(out[src], outLen, outLen + length)
            outLen += length
        } else if (dist >= length) {
            out.copyInto(out, outLen, src, src + length)
            outLen += length
        } else {
            var copied = 0
            while (copied < length) {
                val chunk = (length - copied).coerceAtMost(dist)
                out.copyInto(out, outLen, src, src + chunk)
                outLen += chunk
                src += chunk
                copied += chunk
            }
        }
    }

    private companion object {
        const val MIN_OUT_CAP = 1024
        const val BLOCK_STORED = 0
        const val BLOCK_FIXED = 1
        const val BLOCK_DYNAMIC = 2
        const val END_OF_BLOCK = 256
        const val LEN_SYM_BASE = 257
        const val HLIT_BITS = 5
        const val HLIT_BASE = 257
        const val HDIST_BITS = 5
        const val HCLEN_BITS = 4
        const val HCLEN_BASE = 4
        const val CL_ALPHA_SIZE = 19
        const val CL_LEN_BITS = 3
        const val REPEAT_PREV_SYM = 16
        const val REPEAT_ZERO_SHORT = 17
        const val REPEAT_ZERO_LONG = 18
        const val REPEAT_PREV_BASE = 3
        const val REPEAT_LONG_BITS = 7
        const val REPEAT_LONG_BASE = 11
        const val FIXED_LIT_SIZE = 288
        const val FIXED_DIST_SIZE = 32
        const val FIXED_BAND_1 = 144
        const val FIXED_BAND_2 = 256
        const val FIXED_BAND_3 = 280
        const val BITS_8 = 8
        const val BITS_9 = 9
        const val BITS_7 = 7
        const val BITS_5 = 5

        val CL_ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)
        val LEN_BASE = intArrayOf(
            3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31,
            35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258,
        )
        val LEN_EXTRA = intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2,
            3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0,
        )
        val DIST_BASE = intArrayOf(
            1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193,
            257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577,
        )
        val DIST_EXTRA = intArrayOf(
            0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6,
            7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13,
        )

        val FIXED_LIT_TREE = HuffTree(
            IntArray(FIXED_LIT_SIZE) { i ->
                when {
                    i < FIXED_BAND_1 -> BITS_8
                    i < FIXED_BAND_2 -> BITS_9
                    i < FIXED_BAND_3 -> BITS_7
                    else -> BITS_8
                }
            },
        )
        val FIXED_DIST_TREE = HuffTree(IntArray(FIXED_DIST_SIZE) { BITS_5 })
    }
}
