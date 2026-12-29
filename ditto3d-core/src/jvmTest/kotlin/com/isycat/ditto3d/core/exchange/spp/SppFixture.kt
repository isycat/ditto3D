package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Writes the bytes that the tests read back. Everything follows from the description of the format, and nothing from a real project. */
internal class ByteWriter(private val bigEndian: Boolean = false) {
    private var bytes = ByteArray(1024)
    var size = 0
        private set

    fun raw(more: ByteArray) = apply {
        if (size + more.size > bytes.size) bytes = bytes.copyOf(maxOf(size + more.size, bytes.size * 2))
        more.copyInto(bytes, size)
        size += more.size
    }

    fun u8(value: Int) = raw(byteArrayOf(value.toByte()))

    fun number(value: Long, count: Int) = raw(ByteArray(count) { (value shr (8 * if (bigEndian) count - 1 - it else it)).toByte() })

    fun u16(value: Int) = number(value.toLong(), 2)

    fun i32(value: Int) = number(value.toLong(), 4)

    fun i64(value: Long) = number(value, 8)

    fun floats(vararg values: Float) = apply { values.forEach { i32(it.toRawBits()) } }

    fun text(value: String) = value.encodeToByteArray().let { i32(it.size).raw(it) }

    fun put(at: Int, value: Int) = repeat(4) { bytes[at + it] = (value shr (8 * it)).toByte() }

    fun toBytes(): ByteArray = bytes.copyOf(size)
}

/** A value of a field, with the number of its type. */
internal class Value(val type: Int, val write: (ObjectWriter) -> Unit)

internal class Thing(val name: String, val fields: List<Pair<String, Value>>) {
    /** The same with this [field], in place of one that it has. */
    fun with(field: Pair<String, Value>) = Thing(name, fields.filter { it.first != field.first } + field)
}

internal fun thing(name: String, vararg fields: Pair<String, Value>) = Thing(name, fields.toList())

internal fun float(vararg values: Float) = Value(
    when (values.size) {
        9 -> 13
        16 -> 14
        else -> values.size
    },
) { it.out.floats(*values) }

internal fun int(vararg values: Int) = Value(4 + values.size) { writer -> values.forEach { writer.out.i32(it) } }

internal fun choice(value: Int) = Value(9) { it.out.i32(value) }

internal fun flag(value: Boolean) = Value(10) { it.out.u8(if (value) 255 else 0) }

internal fun unsigned(value: Int) = Value(11) { it.out.i32(value) }

internal fun id(value: Long) = Value(12) { it.out.i64(value) }

internal fun text(value: String) = Value(16) { it.out.text(value) }

internal fun structures(values: List<Thing>) = Value(17) { it.structures(values) }

internal fun one(value: Thing?) = Value(18) { it.write(value) }

internal fun many(values: List<Thing>) = Value(19) { writer ->
    writer.out.i32(values.size)
    values.forEach { writer.write(it) }
}

internal fun bit(value: Long) = Value(21) { it.out.i64(value) }

internal class ObjectWriter {
    val out = ByteWriter()
    private val classes = ArrayList<String>()

    fun file(root: Thing): ByteArray {
        listOf(0x1B7C2FDD, 1, 81, 18, 0).forEach { out.i32(it) }
        write(root)
        return out.toBytes()
    }

    fun write(value: Thing?) {
        val end = out.size
        out.i32(0)
        if (value == null) return
        reference(value)
        value.fields.forEach { it.second.write(this) }
        out.put(end, out.size)
    }

    fun structures(values: List<Thing>) {
        out.i32(values.size)
        if (values.isEmpty()) return
        reference(values.first())
        values.forEach { value -> value.fields.forEach { it.second.write(this) } }
    }

    private fun reference(value: Thing) {
        val shape = value.name + value.fields.joinToString { "${it.first}:${it.second.type}" }
        val known = classes.indexOf(shape)
        out.i32(known)
        if (known >= 0) return
        classes += shape
        out.text(value.name).i32(value.fields.size)
        value.fields.forEach { (name, field) -> out.text(name).i32(field.type) }
    }
}

/** A map of settings with whole numbers, texts, single numbers and vectors. */
internal fun settings(vararg entries: Pair<String, Any>): ByteArray {
    val out = ByteWriter(bigEndian = true)

    fun text(value: String) {
        out.i32(value.length * 2)
        value.forEach { out.u16(it.code) }
    }
    out.i32(entries.size)
    for ((key, value) in entries) {
        text(key)
        out.i32(
            when (value) {
                is Int -> 2
                is Long -> 5
                is String -> 10
                else -> 83
            },
        )
        out.u8(0)
        when (value) {
            is Int -> out.i32(value)
            is Long -> out.i64(value)
            is String -> text(value)
            is DoubleArray -> value.forEach { out.i64(it.toRawBits()) }
        }
    }
    return out.toBytes()
}

/** Packs into one LZ4 block without looking for anything to save, which is allowed. */
internal fun lz4(bytes: ByteArray): ByteArray {
    val out = ByteWriter()
    if (bytes.size < 15) {
        out.u8(bytes.size shl 4)
    } else {
        out.u8(0xF0)
        var left = bytes.size - 15
        while (left >= 255) {
            out.u8(255)
            left -= 255
        }
        out.u8(left)
    }
    return out.raw(bytes).toBytes()
}

/** An HDF5 file of the older form, with each entry of [files] as a plain dataset at its path. */
internal fun container(files: Map<String, ByteArray>): ByteArray = ContainerWriter().write(files)

private class ContainerWriter {
    private val out = ByteWriter()

    fun write(files: Map<String, ByteArray>): ByteArray {
        // Everything is written before what refers to it, so the head gets its place at the end.
        out.raw(ByteArray(HEAD))
        val root = group(files)
        val head = ByteWriter()
        head.raw(byteArrayOf(0x89.toByte(), 0x48, 0x44, 0x46, 0x0D, 0x0A, 0x1A, 0x0A))
        head.raw(byteArrayOf(0, 0, 0, 0, 0, 8, 8, 0)).u16(4).u16(16).i32(0)
        head.i64(0).i64(-1).i64(out.size.toLong()).i64(-1)
        head.i64(0).i64(root).i64(0).raw(ByteArray(16))
        val bytes = out.toBytes()
        head.toBytes().copyInto(bytes)
        return bytes
    }

    private fun group(files: Map<String, ByteArray>): Long {
        val entries = files.keys.map { it.substringBefore('/') }.distinct().sorted().map { name ->
            val own = files[name]
            name to
                if (own !=
                    null
                ) {
                    dataset(own)
                } else {
                    group(files.filterKeys { it.startsWith("$name/") }.mapKeys { it.key.substringAfter('/') })
                }
        }
        val names = ByteWriter().raw(ByteArray(8))
        val places = entries.map { (name, _) -> names.size.toLong().also { names.raw(name.encodeToByteArray()).u8(0) } }
        val nameData = at { raw(names.toBytes()) }
        val heap = at { raw("HEAP".encodeToByteArray()).i32(0).i64(names.size.toLong()).i64(1).i64(nameData) }
        val table = at {
            raw("SNOD".encodeToByteArray()).u8(1).u8(0).u16(entries.size)
            entries.forEachIndexed { i, entry -> i64(places[i]).i64(entry.second).raw(ByteArray(24)) }
        }
        val tree = at { raw("TREE".encodeToByteArray()).u8(0).u8(0).u16(1).i64(-1).i64(-1).i64(0).i64(table).i64(0) }
        return header(0x11 to ByteWriter().i64(tree).i64(heap).toBytes())
    }

    private fun dataset(bytes: ByteArray): Long {
        val data = at { raw(bytes) }
        val size = bytes.size.toLong()
        return header(
            0x01 to ByteWriter().raw(byteArrayOf(1, 1, 1, 0, 0, 0, 0, 0)).i64(size).i64(size).toBytes(),
            0x03 to ByteWriter().raw(byteArrayOf(0x10, 0, 0, 0)).i32(1).u16(0).u16(8).i32(0).toBytes(),
            0x08 to ByteWriter().raw(byteArrayOf(3, 1)).i64(data).i64(size).raw(ByteArray(6)).toBytes(),
        )
    }

    private fun header(vararg messages: Pair<Int, ByteArray>): Long = at {
        u8(1).u8(0).u16(messages.size).i32(1).i32(messages.sumOf { it.second.size + 8 }).i32(0)
        messages.forEach { (type, body) -> u16(type).u16(body.size).i32(0).raw(body) }
    }

    private fun at(write: ByteWriter.() -> Unit): Long {
        while (out.size % 8 != 0) out.u8(0)
        val start = out.size.toLong()
        out.write()
        return start
    }

    private companion object {
        const val HEAD = 96
    }
}

/** The model of the tests: one square for each material, 2 wide and 2 high, with its UVs from 0 to 1. The second one stands behind the first. */
internal fun scene(vararg materials: Pair<String, Long>, center: FloatArray = floatArrayOf(0f, 0f, 0f), radius: Float = 1f): ByteArray {
    fun block(write: ByteWriter.() -> Unit): ByteArray {
        val body = ByteWriter().apply(write).toBytes()
        return ByteWriter().i64(body.size + 8L).raw(body).toBytes()
    }

    val identity = FloatArray(16) { if (it % 5 == 0) 1f else 0f }
    val node = block {
        text("root").floats(*identity).i32(0).i32(0).i32(0).i32(0).u8(1).u8(0)
        i32(4).text("Flag").text("Other").text("ALG_PRE_NORMALIZATION_CENTER").text("ALG_PRE_NORMALIZATION_RADIUS")
        i32(4).i32(0).u8(1).u8(0).i32(6).floats(*identity).i32(5).floats(*center).i32(3).floats(radius)
    }
    val meshes = materials.indices.map { i ->
        block {
            val z = -i.toFloat()
            text("Square $i").i32(4).i32(i).i32(0x107).i32(4)
            floats(-1f, -1f, z, 1f, -1f, z, 1f, 1f, z, -1f, 1f, z)
            repeat(3) {
                i32(4)
                repeat(4) { floats(0f, 0f, 1f) }
            }
            i32(2).i32(4).floats(0f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f)
            i32(2).i32(1).i32(3).i32(0).i32(1).i32(2).i32(0).i32(3).i32(0).i32(2).i32(3).i32(0)
        }
    }
    val slots = materials.map { (name, id) ->
        block {
            i32(2)
            raw(block { text("?mat.name").i32(0).i32(0).i32(3).i32(name.length + 5).text(name).u8(0) })
            raw(block { text("\$mat.uid").i32(0).i32(0).i32(5).i32(8).i64(id) })
        }
    }
    val content = block {
        i32(8).raw(node).i32(meshes.size)
        meshes.forEach { raw(it) }
        i32(slots.size)
        slots.forEach { raw(it) }
        repeat(4) { i32(0) }
    }
    return ByteWriter().raw("ASSIMP.binary-dump.".encodeToByteArray().copyOf(44)).i32(1).i32(7).i32(0).i32(17).u16(0).u16(0)
        .raw(ByteArray(448) { 0xCD.toByte() }).raw(content).toBytes()
}

/** A ball with a radius of 1. Its front, towards +z, is in the middle of the texture. */
internal fun ball(rows: Int = 64): SppScene {
    val places = List((rows + 1) * (rows + 1)) { (it % (rows + 1)).toFloat() / rows to (it / (rows + 1)).toFloat() / rows }
    val positions = places.flatMap { (u, v) ->
        val around = (u - 0.5f) * 2 * PI.toFloat()
        val up = (v - 0.5f) * PI.toFloat()
        listOf(cos(up) * sin(around), sin(up), cos(up) * cos(around))
    }.toFloatArray()
    val triangles = (0 until rows * rows).flatMap {
        val a = it / rows * (rows + 1) + it % rows
        listOf(a, a + 1, a + rows + 2, a, a + rows + 2, a + rows + 1)
    }.toIntArray()
    val mesh = SppSceneMesh("Ball", 0, positions, positions, places.flatMap { listOf(it.first, it.second) }.toFloatArray(), triangles)
    return SppScene(listOf(mesh), listOf(SppSceneMaterial("Ball", 0)), FloatArray(3), 1f)
}
