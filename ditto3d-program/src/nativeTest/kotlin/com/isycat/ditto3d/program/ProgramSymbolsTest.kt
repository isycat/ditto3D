package com.isycat.ditto3d.program

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The names that a report from Windows gets, read from a program made here by hand. */
class ProgramSymbolsTest {
    private val bytes = ArrayList<Byte>()

    private fun number(value: Int, size: Int) = repeat(size) { bytes += (value shr (it * 8)).toByte() }

    private fun text(text: String, size: Int) {
        val encoded = text.encodeToByteArray()
        repeat(size) { bytes += encoded.getOrElse(it) { 0 } }
    }

    private fun symbol(name: String, place: Int, section: Int = 1, type: Int = 0x20, extra: Int = 0) {
        text(name, 8)
        symbolRest(place, section, type, extra)
    }

    private fun symbolRest(place: Int, section: Int, type: Int, extra: Int) {
        number(place, 4)
        number(section, 2)
        number(type, 2)
        number(2, 1)
        number(extra, 1)
    }

    /** A program with one section, whose code starts 0x1000 into it. */
    private fun program(symbolCount: Int, symbols: () -> Unit): ByteArray {
        text("MZ", 60)
        number(64, 4)
        text("PE", 4)
        number(0x8664, 2)
        number(1, 2)
        number(0, 4)
        number(if (symbolCount == 0) 0 else 64 + 24 + 40, 4)
        number(symbolCount, 4)
        number(0, 4)
        text(".text", 12)
        number(0x1000, 4)
        text("", 24)
        symbols()
        val strings = "a_rather_long_name"
        number(4 + strings.length + 1, 4)
        text(strings, strings.length + 1)
        return bytes.toByteArray()
    }

    private fun read(program: ByteArray): ProgramSymbols? = runBlocking {
        ProgramSymbols.of("ditto3D.exe", program.size.toLong()) { from, length -> program.copyOfRange(from.toInt(), from.toInt() + length) }
    }

    @Test
    fun placesGetTheNameOfTheFunctionTheyAreIn() {
        val symbols = read(
            program(symbolCount = 5) {
                symbol("second", place = 0x200, extra = 1)
                text("", 18)
                number(0, 4)
                number(4, 4)
                symbolRest(place = 0x100, section = 1, type = 0x20, extra = 0)
                symbol("number", place = 0x180, type = 0)
                symbol("nowhere", place = 0x150, section = 0)
            },
        )
        assertNotNull(symbols)
        assertEquals("#0 ditto3D.exe+0x1108 (a_rather_long_name+0x8)", symbols.name("#0 ditto3D.exe+0x1108"))
        assertEquals("ditto3D.exe+0x11ff (a_rather_long_name+0xff)\n", symbols.name("ditto3D.exe+0x11ff\n"))
        assertEquals("ditto3D.exe+0x1200 (second+0x0)", symbols.name("ditto3D.exe+0x1200"))
        for (kept in listOf("ditto3D.exe+0x1200 (main+0x1)", "ditto3D.exe+0x10", "ditto3D.dll+0x1200", "ntdll.dll+0x1200")) {
            assertEquals(kept, symbols.name(kept))
        }
    }

    @Test
    fun aProgramWithoutATableHasNoNames() = assertNull(read(program(symbolCount = 0) {}))
}
