package com.isycat.ditto3d.core

/**
 * Main input item of a multi-axis HID report descriptor (direct port of dittoCAD's `MotionReports.kt`).
 */
data class HidInputItem(
    val reportId: Int,
    val bitOffset: Int,
    val size: Int,
    val count: Int,
    val logicalMin: Int,
    val logicalMax: Int,
    val usages: List<Int>,
    val variable: Boolean,
) {
    val axes: List<AxisField>
        get() = if (!variable || usages.isEmpty()) {
            emptyList()
        } else {
            (0 until count).mapNotNull { i ->
                MotionAxis.entries.getOrNull(usages.getOrElse(i) { usages.last() } - FIRST_AXIS)
                    ?.let { AxisField(it, reportId, bitOffset + i * size, size, logicalMin, logicalMax) }
            }
        }

    private companion object {
        const val FIRST_AXIS = (MotionLayout.GENERIC_DESKTOP shl 16) or 0x30
    }
}

/** Parses a HID 1.11 report descriptor for multi-axis controller axes (exact port from dittoCAD). */
fun parseMotionDescriptor(descriptor: ByteArray): MotionLayout? = MotionDescriptorParser(descriptor).layout()

class MotionDescriptorParser(private val bytes: ByteArray) {
    private data class Globals(
        val usagePage: Int = 0,
        val logicalMin: Int = 0,
        val logicalMax: Int = 0,
        val reportSize: Int = 0,
        val reportCount: Int = 0,
        val reportId: Int = 0,
    )

    private var globals = Globals()
    private val pushed = ArrayDeque<Globals>()
    private val usages = mutableListOf<Int>()
    private var usageMin: Int? = null
    private var usageMax: Int? = null
    private val collections = ArrayDeque<Int>()
    private val offsets = HashMap<Int, Int>()
    private val items = mutableListOf<HidInputItem>()
    private var numbered = false

    fun layout(): MotionLayout? {
        var at = 0
        while (at < bytes.size) {
            val prefix = bytes[at].toInt() and BYTE
            if (prefix == LONG_ITEM) {
                at += LONG_HEAD + (bytes.getOrNull(at + 1)?.toInt()?.and(BYTE) ?: 0)
                continue
            }
            val size = SIZES[prefix and TWO_BITS]
            if (at + 1 + size > bytes.size) break
            item((prefix shr 2) and TWO_BITS, prefix shr TAG_SHIFT, at + 1, size)
            at += 1 + size
        }
        val fields = items.flatMap { it.axes }
        return if (fields.isEmpty()) null else MotionLayout(fields, numbered)
    }

    private fun unsigned(from: Int, size: Int): Int =
        (0 until size).fold(0) { value, i -> value or ((bytes[from + i].toInt() and BYTE) shl (i * Byte.SIZE_BITS)) }

    private fun signed(from: Int, size: Int): Int {
        val value = unsigned(from, size)
        val bits = size * Byte.SIZE_BITS
        return if (size in 1..3 && value and (1 shl (bits - 1)) != 0) value - (1 shl bits) else value
    }

    private fun item(type: Int, tag: Int, from: Int, size: Int) {
        val data = unsigned(from, size)
        when (type) {
            MAIN -> main(tag, data)
            GLOBAL -> global(tag, data, signed(from, size))
            LOCAL -> local(tag, if (size == EXTENDED_USAGE) data else (globals.usagePage shl USAGE_BITS) or data)
        }
    }

    private fun main(tag: Int, data: Int) {
        when (tag) {
            INPUT -> input(data)
            COLLECTION -> collections.addLast(usages.firstOrNull() ?: 0)
            END_COLLECTION -> collections.removeLastOrNull()
        }
        usages.clear()
        usageMin = null
        usageMax = null
    }

    private fun global(tag: Int, data: Int, signed: Int) {
        globals = when (tag) {
            USAGE_PAGE -> globals.copy(usagePage = data)
            LOGICAL_MIN -> globals.copy(logicalMin = signed)
            LOGICAL_MAX -> globals.copy(logicalMax = signed)
            REPORT_SIZE -> globals.copy(reportSize = data)
            REPORT_ID -> globals.copy(reportId = data).also { numbered = true }
            REPORT_COUNT -> globals.copy(reportCount = data)
            PUSH -> globals.also { pushed.addLast(it) }
            POP -> pushed.removeLastOrNull() ?: globals
            else -> globals
        }
    }

    private fun local(tag: Int, usage: Int) {
        when (tag) {
            USAGE -> usages += usage
            USAGE_MIN -> usageMin = usage
            USAGE_MAX -> usageMax = usage
        }
    }

    private fun input(flags: Int) {
        val g = globals
        val start = offsets[g.reportId] ?: 0
        offsets[g.reportId] = start + g.reportSize * g.reportCount
        if (MULTI_AXIS !in collections) return
        val ranged = usageMin?.let { low -> usageMax?.let { high -> (low..high).toList() } }.orEmpty()
        val variable = flags and CONSTANT == 0 && flags and VARIABLE != 0
        val named = usages.toList().ifEmpty { ranged }
        items += HidInputItem(g.reportId, start, g.reportSize, g.reportCount, g.logicalMin, g.logicalMax, named, variable)
    }

    private companion object {
        const val BYTE = 0xFF
        const val LONG_ITEM = 0xFE
        val SIZES = intArrayOf(0, 1, 2, 4)
        const val TWO_BITS = 3
        const val TAG_SHIFT = 4
        const val LONG_HEAD = 3
        const val EXTENDED_USAGE = 4
        const val USAGE_BITS = 16
        const val MAIN = 0
        const val GLOBAL = 1
        const val LOCAL = 2
        const val INPUT = 0x8
        const val COLLECTION = 0xA
        const val END_COLLECTION = 0xC
        const val USAGE_PAGE = 0x0
        const val LOGICAL_MIN = 0x1
        const val LOGICAL_MAX = 0x2
        const val REPORT_SIZE = 0x7
        const val REPORT_ID = 0x8
        const val REPORT_COUNT = 0x9
        const val PUSH = 0xA
        const val POP = 0xB
        const val USAGE = 0x0
        const val USAGE_MIN = 0x1
        const val USAGE_MAX = 0x2
        const val CONSTANT = 1
        const val VARIABLE = 2
        const val MULTI_AXIS = (MotionLayout.GENERIC_DESKTOP shl USAGE_BITS) or MotionLayout.MULTI_AXIS_CONTROLLER
    }
}
