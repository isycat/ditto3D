package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException
import com.isycat.ditto3d.core.exchange.binary.count
import com.isycat.ditto3d.core.exchange.binary.f32At
import com.isycat.ditto3d.core.exchange.binary.floats
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unreadable

/** A field of a class, as the file itself describes it. [type] is the number that says how its value is written. */
internal class SppField(val name: String, val type: Int)

internal class SppClass(val name: String, val fields: List<SppField>) {
    private val places = fields.withIndex().associate { it.value.name to it.index }

    fun placeOf(field: String): Int = places[field] ?: -1

    /** Where each field begins inside a value of this class, and at the end the size of it all. Null if the size isn't always the same. */
    val offsets: IntArray? = fixedOffsets()

    private fun fixedOffsets(): IntArray? {
        val out = IntArray(fields.size + 1)
        fields.forEachIndexed { i, field -> out[i + 1] = out[i] + (SppTypes.sizeOf(field.type) ?: return null) }
        return out
    }
}

/** The numbers that the file uses for the types of its fields. */
internal object SppTypes {
    const val FLOAT = 1
    const val FLOAT4 = 4
    const val INT = 5
    const val INT4 = 8
    const val CHOICE = 9
    const val FLAG = 10
    const val UNSIGNED = 11
    const val LONG = 12
    const val MATRIX3 = 13
    const val MATRIX4 = 14
    const val REFERENCE = 15
    const val TEXT = 16
    const val STRUCTURES = 17
    const val OBJECT = 18
    const val OBJECTS = 19
    const val PART = 20
    const val CHANNEL = 21
    const val LAST = CHANNEL

    private const val MATRIX3_FLOATS = 9
    private const val MATRIX4_FLOATS = 16

    /** How many floats a value of [type] has, or 0 if it is something else. */
    fun floats(type: Int): Int = when (type) {
        in FLOAT..FLOAT4 -> type
        MATRIX3 -> MATRIX3_FLOATS
        MATRIX4 -> MATRIX4_FLOATS
        else -> 0
    }

    fun ints(type: Int): Int = if (type in INT..INT4) type - INT + 1 else 0

    /** The bytes that a value of [type] takes, or null where that depends on the value. */
    fun sizeOf(type: Int): Int? = when (type) {
        in FLOAT..FLOAT4, MATRIX3, MATRIX4 -> floats(type) * Float.SIZE_BYTES
        in INT..INT4 -> ints(type) * Int.SIZE_BYTES
        CHOICE, UNSIGNED -> Int.SIZE_BYTES
        FLAG -> 1
        LONG, REFERENCE, CHANNEL -> Long.SIZE_BYTES
        else -> null
    }
}

/**
 * An object out of the file. Its values are found by the name of the field, because every file brings its own classes. A field that is
 * missing, or of another type than expected, gives null.
 */
internal class SppObject(val type: SppClass, private val values: Array<Any?>) {
    val className: String get() = type.name

    private inline fun <reified T> value(field: String): T? = values.getOrNull(type.placeOf(field)) as? T

    fun text(field: String): String? = value(field)

    fun flag(field: String): Boolean? = value(field)

    fun floats(field: String): FloatArray? = value(field)

    fun ints(field: String): IntArray? = value(field)

    fun int(field: String): Int? = value<Long>(field)?.toInt() ?: ints(field)?.singleOrNull()

    fun long(field: String): Long? = value(field)

    fun child(field: String): SppObject? = value(field)

    /** The objects of a list, whichever of the two kinds of lists the file keeps them in. */
    fun children(field: String): List<SppObject> = value<SppObjectList>(field)?.items ?: structures(field)?.objects()?.toList().orEmpty()

    fun structures(field: String): SppStructures? = value(field)

    /** All objects in the values of this one. */
    val inside: Sequence<SppObject>
        get() = values.asSequence().flatMap { value ->
            when (value) {
                is SppObject -> sequenceOf(value)
                is SppObjectList -> value.items.asSequence()
                is SppStructures -> value.objects()
                else -> emptySequence()
            }
        }
}

internal fun SppObject.float(field: String): Float? = floats(field)?.singleOrNull()

/** The first object of the class [name] in this one, however deep. */
internal fun SppObject.find(name: String): SppObject? = if (className == name) this else inside.firstNotNullOfOrNull { it.find(name) }

private class SppObjectList(val items: List<SppObject>)

/** A list of plain values of one class. The long ones, such as the points of strokes, stay packed until they are asked for. */
internal class SppStructures private constructor(
    val type: SppClass?,
    val size: Int,
    private val packed: ByteReader?,
    private val unpacked: List<SppObject>,
) {
    constructor(type: SppClass, unpacked: List<SppObject>) : this(type, unpacked.size, null, unpacked)

    /** The values stand one after the other from [packed]'s position on, all with the same size. */
    constructor(type: SppClass, size: Int, packed: ByteReader) : this(type, size, packed, emptyList())

    constructor() : this(null, 0, null, emptyList())

    private val start = packed?.position ?: 0

    /** Packed ones are read one by one as the sequence goes on. */
    fun objects(): Sequence<SppObject> =
        if (packed == null) unpacked.asSequence() else (0 until size).asSequence().map { SppObject(checkNotNull(type), readFixed(it)) }

    /** One number out of the floats of [field] in the value [index], without unpacking the rest. */
    fun float(index: Int, field: String, component: Int = 0): Float? {
        val place = type?.placeOf(field) ?: return null
        val offsets = type.offsets
        if (packed == null || offsets == null) return unpacked.getOrNull(index)?.floats(field)?.getOrNull(component)
        if (place < 0 || component >= SppTypes.floats(type.fields[place].type)) return null
        return packed.f32At(start + index * offsets.last() + offsets[place] + component * Float.SIZE_BYTES)
    }

    /** Resolves one float [field]/[component] once so loops read primitive floats without per-element map lookups. */
    fun floatField(field: String, component: Int = 0): SppFloatField {
        val place = type?.placeOf(field) ?: -1
        val offsets = type?.offsets
        if (packed != null && offsets != null) {
            val valid = place >= 0 && component < SppTypes.floats(type.fields[place].type)
            val offset = if (valid) start + offsets[place] + component * Float.SIZE_BYTES else -1
            return SppFloatField(packed, offset, offsets.last(), emptyList(), field, component)
        }
        return SppFloatField(null, -1, 0, unpacked, field, component)
    }

    private fun readFixed(index: Int): Array<Any?> {
        val fields = checkNotNull(type).fields
        val reader = checkNotNull(packed).from(start + index * checkNotNull(type.offsets).last())
        return Array(fields.size) { reader.simpleValue(fields[it].type) }
    }
}

/** Pre-resolved primitive float reader for one field/component across an [SppStructures] table; returns `Float.NaN` if absent. */
internal class SppFloatField(
    private val packed: ByteReader?,
    private val firstOffset: Int,
    private val stride: Int,
    private val unpacked: List<SppObject>,
    private val field: String,
    private val component: Int,
) {
    fun get(index: Int): Float {
        if (packed != null) {
            return if (firstOffset < 0) Float.NaN else packed.f32At(firstOffset + index * stride)
        }
        return unpacked.getOrNull(index)?.floats(field)?.getOrNull(component) ?: Float.NaN
    }
}

/** A reader of its own for the same bytes, as several processor cores may read them at once. */
private fun ByteReader.from(position: Int) = ByteReader(bytes, position, end)

/** Reads a value whose size follows from its type. */
private fun ByteReader.simpleValue(type: Int): Any {
    val floats = SppTypes.floats(type)
    val ints = SppTypes.ints(type)
    return when {
        floats > 0 -> floats(floats)
        ints > 0 -> IntArray(ints) { i32() }
        type == SppTypes.CHOICE -> i32().toLong()
        type == SppTypes.UNSIGNED -> u32()
        type == SppTypes.FLAG -> u8() != 0
        else -> i64()
    }
}

/** What a file in the self-describing encoding holds. [damage] says what could not be read of it, and is empty for a sound file. */
internal class SppObjectFile(val root: SppObject?, val damage: List<SppDamage>)

/** A part of the file that could not be read to its end. What came before the damage is kept. */
internal class SppDamage(val className: String, val reason: String)

/** Reads files that describe their own classes, such as the document with the layers. */
internal class SppObjectReader private constructor(bytes: ByteArray) {
    private val input = ByteReader(bytes)
    private val classes = ArrayList<SppClass>()
    private val damage = ArrayList<SppDamage>()
    private var depth = 0
    private var objects = 0

    private fun read(): SppObjectFile {
        if (input.remaining < HEADER_SIZE || input.i32() != MAGIC) unreadable("The project has no readable layers")
        input.seek(HEADER_SIZE)
        return SppObjectFile(readObject(input.end), damage)
    }

    /** Reads one object, which has to end at [limit] at the latest. */
    private fun readObject(limit: Int): SppObject? {
        val end = input.u32()
        if (end == 0L) return null
        if (end < input.position || end > limit) unreadable("An object of the project ends outside of its place")
        if (++objects > MAX_OBJECTS || depth >= MAX_DEPTH) unreadable("The project has too many layers inside each other")
        depth++
        val read = readFields(end.toInt())
        depth--
        input.seek(end.toInt())
        return read
    }

    /** Reads the class and the values. Where that fails, or they don't end where the object does, it keeps what it has. */
    private fun readFields(end: Int): SppObject? {
        val depthBefore = depth
        var read: SppObject? = null
        val problem = try {
            val type = readClassReference()
            val values = arrayOfNulls<Any?>(type.fields.size)
            read = SppObject(type, values)
            type.fields.forEachIndexed { i, field -> values[i] = readValue(field.type, end) }
            if (input.position == end) return read
            "It is longer than its fields"
        } catch (e: UnreadableFileException) {
            depth = depthBefore
            e.message.orEmpty()
        }
        damage += SppDamage(read?.className.orEmpty(), problem)
        // The classes that the skipped part introduces still count for those that come later.
        findSkippedClasses(end)
        return read
    }

    private fun readValue(type: Int, limit: Int): Any? {
        val size = SppTypes.sizeOf(type)
        if (input.position + (size ?: 0) > limit) unreadable("Its fields are longer than it is")
        if (size != null) return input.simpleValue(type)
        return when (type) {
            SppTypes.TEXT -> input.text(input.count(1))
            SppTypes.OBJECT, SppTypes.PART -> readObject(limit)
            SppTypes.OBJECTS -> readObjects(limit)
            SppTypes.STRUCTURES -> readStructures(limit)
            else -> unreadable("It has a field of the unknown type $type")
        }
    }

    private fun readObjects(limit: Int): SppObjectList {
        val count = input.count(Int.SIZE_BYTES)
        val items = ArrayList<SppObject>()
        repeat(count) { readObject(limit)?.let { items += it } }
        return SppObjectList(items)
    }

    private fun readStructures(limit: Int): SppStructures {
        val count = input.count(1)
        if (count == 0) return SppStructures()
        val type = readClassReference()
        val size = type.offsets?.last()
        if (size != null) {
            if (size == 0) unreadable("It has a list without content")
            input.requireRoom(count.toLong(), size)
            val packed = ByteReader(input.bytes, input.position, limit)
            input.skip(count * size)
            return SppStructures(type, count, packed)
        }
        return SppStructures(type, List(count) { SppObject(type, Array(type.fields.size) { readValue(type.fields[it].type, limit) }) })
    }

    private fun readClassReference(): SppClass {
        val number = input.i32()
        if (number == NEW_CLASS) return readClass().also { classes += it }
        return classes.getOrNull(number) ?: unreadable("It is of an unknown class")
    }

    private fun readClass(): SppClass {
        val name = readIdentifier()
        val smallestField = 2 * Int.SIZE_BYTES
        val count = input.count(smallestField)
        if (count > MAX_FIELDS) unreadable("A class of the project has too many fields")
        return SppClass(name, List(count) { SppField(readIdentifier(), input.i32()) })
    }

    private fun readIdentifier(): String {
        val length = input.count(1)
        if (length !in 1..MAX_IDENTIFIER) unreadable("A class of the project has no name")
        return input.text(length)
    }

    /** Looks for class descriptions in the part between here and [end] that could not be read in order. */
    private fun findSkippedClasses(end: Int) {
        var at = input.position
        while (at <= end - Int.SIZE_BYTES) {
            input.seek(at)
            val found = if (input.i32() == NEW_CLASS) readPlausibleClass(end) else null
            if (found == null) {
                at++
            } else {
                classes += found
                at = input.position
            }
        }
    }

    private fun readPlausibleClass(end: Int): SppClass? {
        val found = try {
            readClass()
        } catch (_: UnreadableFileException) {
            return null
        }
        val plain = isIdentifier(found.name) && found.fields.all { isIdentifier(it.name) && it.type in 1..SppTypes.LAST }
        return if (plain && input.position <= end) found else null
    }

    private fun isIdentifier(name: String): Boolean = name.all { it.isLetterOrDigit() || it == '_' || it == ':' } && !name[0].isDigit()

    companion object {
        private const val MAGIC = 0x1B7C2FDD
        private const val HEADER_SIZE = 20
        private const val NEW_CLASS = -1
        private const val MAX_FIELDS = 4_096
        private const val MAX_IDENTIFIER = 256
        private const val MAX_DEPTH = 256
        private const val MAX_OBJECTS = 20_000_000

        fun read(bytes: ByteArray): SppObjectFile = SppObjectReader(bytes).read()
    }
}
