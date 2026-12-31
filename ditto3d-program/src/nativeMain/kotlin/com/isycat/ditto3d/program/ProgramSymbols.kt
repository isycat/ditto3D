package com.isycat.ditto3d.program

private const val DOS_HEADER = 64L
private const val PE_OFFSET_AT = 60
private const val PE_HEADER = 24
private const val SECTIONS_AT = 6
private const val SYMBOL_TABLE_AT = 12
private const val SYMBOL_COUNT_AT = 16
private const val OPTIONAL_HEADER_SIZE_AT = 20
private const val SECTION_BYTES = 40
private const val SECTION_ADDRESS_AT = 12
private const val SYMBOL_BYTES = 18
private const val SHORT_NAME = 8
private const val VALUE_AT = 8
private const val SECTION_AT = 12
private const val TYPE_AT = 14
private const val EXTRA_RECORDS_AT = 17
private const val FUNCTION_TYPE = 0x20
private const val HEX = 16
private const val LONGEST_NAME = 200

/** `ditto3D.exe+0x1a2b` for the [file] ditto3D.exe, unless a name follows already. */
private fun placeIn(file: String) = Regex("""${Regex.escape(file)}\+0x([0-9a-f]+)(?! \()""", RegexOption.IGNORE_CASE)

/**
 * The names of the functions in a Windows program, by the place where each begins. Windows' own tools don't read the table
 * that our linker writes them into, so a report made there only says how far into the program each call was.
 */
internal class ProgramSymbols private constructor(file: String, private val starts: IntArray, private val names: (Int) -> String) {
    private val places = placeIn(file)

    /** [text] with the function's name after every place in the program. */
    fun name(text: String): String = places.replace(text) { found ->
        val place = found.groupValues[1].toLongOrNull(HEX)?.takeIf { it <= Int.MAX_VALUE }?.toInt()
        found.value + (place?.let(::at)?.let { " ($it)" }.orEmpty())
    }

    private fun at(place: Int): String? {
        var low = 0
        var high = starts.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (starts[middle] <= place) low = middle + 1 else high = middle
        }
        val found = low - 1
        return if (found < 0) null else "${names(found).take(LONGEST_NAME)}+0x${(place - starts[found]).toString(HEX)}"
    }

    companion object {
        fun missingIn(text: String, file: String): Boolean = placeIn(file).containsMatchIn(text)

        /** The names in the program [file] of [size] bytes, which [read] gives from an offset on. Null when it has none. */
        suspend fun of(file: String, size: Long, read: suspend (from: Long, length: Int) -> ByteArray): ProgramSymbols? {
            val pe = read(0, DOS_HEADER.toInt()).int(PE_OFFSET_AT).toLong()
            val header = read(pe, PE_HEADER)
            val sectionCount = header.short(SECTIONS_AT)
            val table = header.int(SYMBOL_TABLE_AT).toUInt().toLong()
            val count = header.int(SYMBOL_COUNT_AT)
            val end = table + count.toLong() * SYMBOL_BYTES
            if (table == 0L || count <= 0 || end >= size) return null
            val sections = read(pe + PE_HEADER + header.short(OPTIONAL_HEADER_SIZE_AT), sectionCount * SECTION_BYTES)
            val addresses = IntArray(sectionCount) { sections.int(it * SECTION_BYTES + SECTION_ADDRESS_AT) }
            val symbols = read(table, count * SYMBOL_BYTES)
            val strings = read(end, (size - end).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

            // The place in the upper half, and the record's number in the lower one.
            val found = LongArray(count)
            var functions = 0
            var record = 0
            while (record < count) {
                val at = record * SYMBOL_BYTES
                val section = symbols.short(at + SECTION_AT)
                if (symbols.short(at + TYPE_AT) == FUNCTION_TYPE && section in 1..sectionCount) {
                    val place = addresses[section - 1] + symbols.int(at + VALUE_AT)
                    found[functions++] = (place.toLong() shl Int.SIZE_BITS) or record.toLong()
                }
                record += 1 + symbols[at + EXTRA_RECORDS_AT].toUByte().toInt()
            }
            if (functions == 0) return null
            val sorted = found.copyOf(functions).apply { sort() }
            return ProgramSymbols(file, IntArray(functions) { (sorted[it] shr Int.SIZE_BITS).toInt() }) { index ->
                val at = sorted[index].toInt() * SYMBOL_BYTES
                // A long name is a zero and where it stands among the strings.
                if (symbols.int(at) == 0) strings.text(symbols.int(at + Int.SIZE_BYTES)) else symbols.text(at, SHORT_NAME)
            }
        }
    }
}

private fun ByteArray.short(at: Int): Int = this[at].toUByte().toInt() or (this[at + 1].toUByte().toInt() shl Byte.SIZE_BITS)

private fun ByteArray.int(at: Int): Int = short(at) or (short(at + 2) shl Short.SIZE_BITS)

private fun ByteArray.text(at: Int, longest: Int = Int.MAX_VALUE): String {
    var end = at
    while (end < size && end - at < longest && this[end] != 0.toByte()) end++
    return decodeToString(at, end)
}
