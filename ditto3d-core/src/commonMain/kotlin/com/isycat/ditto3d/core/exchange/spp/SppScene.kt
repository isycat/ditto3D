package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.count
import com.isycat.ditto3d.core.exchange.binary.floats
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unreadable

/** A material slot of the model. [id] is the number that the document knows it by, or 0 if it has none. */
internal class SppSceneMaterial(val name: String, val id: Long)

/** A part of the model with one material. Positions and normals have three numbers for each vertex, and [uvs] two, with v going up. */
internal class SppSceneMesh(
    val name: String,
    val material: Int,
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val triangles: IntArray,
)

/** The model as it is stored: moved and scaled so that it fits into a ball of radius 1. [center] and [radius] undo that. */
internal class SppScene(val meshes: List<SppSceneMesh>, val materials: List<SppSceneMaterial>, val center: FloatArray, val radius: Float)

/** Reads the model inside of a project. It is stored in blocks that begin with their own size. */
internal class SppSceneReader private constructor(private val input: ByteReader) {
    private var center = FloatArray(VECTOR)
    private var radius = 1f

    private fun read(): SppScene {
        if (input.text(SIGNATURE.length) != SIGNATURE) unreadable("The project has no readable model")
        input.seek(FLAGS_AT)
        if (input.u32() != 0L) unreadable("The model of the project is stored in a way that can't be read")
        input.seek(HEADER_SIZE)
        val scene = block(input)
        scene.skip(Int.SIZE_BYTES)
        readRoot(block(scene))
        val meshes = List(scene.count(Long.SIZE_BYTES)) { readMesh(block(scene)) }
        val materials = List(scene.count(Long.SIZE_BYTES)) { readMaterial(block(scene)) }
        return SppScene(meshes, materials, center, radius)
    }

    /** The content of the block at the reader's position, which then stands behind it. */
    private fun block(from: ByteReader): ByteReader {
        val size = from.i64() - Long.SIZE_BYTES
        from.requireRoom(size, 1)
        val start = from.skip(size.toInt())
        return ByteReader(from.bytes, start, start + size.toInt())
    }

    private fun readText(from: ByteReader): String = from.text(from.count(1))

    /** Only the values that the outermost node has beside its children matter: where the model was, and how large. */
    private fun readRoot(node: ByteReader) {
        readText(node)
        node.floats(MATRIX)
        node.skip(2 * Int.SIZE_BYTES)
        node.skip(node.count(Int.SIZE_BYTES) * Int.SIZE_BYTES)
        repeat(node.count(Long.SIZE_BYTES)) { block(node) }
        node.skip(Short.SIZE_BYTES)
        val names = List(node.count(Int.SIZE_BYTES)) { readText(node) }
        val count = node.count(Int.SIZE_BYTES)
        for (i in 0 until count) {
            val floats = when (node.i32()) {
                VALUE_FLAG -> FloatArray(0).also { node.skip(Short.SIZE_BYTES) }
                VALUE_FLOAT -> node.floats(1)
                VALUE_VECTOR -> node.floats(VECTOR)
                VALUE_MATRIX -> node.floats(MATRIX)
                // Without its size nothing behind it can be found.
                else -> return
            }
            when (names.getOrNull(i)) {
                "ALG_PRE_NORMALIZATION_CENTER" -> if (floats.size == VECTOR && floats.all { it.isFinite() }) center = floats
                "ALG_PRE_NORMALIZATION_RADIUS" -> floats.singleOrNull()?.takeIf { it.isFinite() && it > 0f }?.let { radius = it }
            }
        }
    }

    private fun readMesh(mesh: ByteReader): SppSceneMesh {
        val name = readText(mesh)
        mesh.skip(Int.SIZE_BYTES)
        val material = mesh.i32()
        val arrays = mesh.i32()
        if (arrays and HAS_POSITIONS == 0) unreadable("The model of the project has no vertices")
        val vertices = mesh.count(VECTOR * Float.SIZE_BYTES)
        val positions = mesh.floats(vertices * VECTOR)
        val normals = if (arrays and HAS_NORMALS != 0) readVectors(mesh, vertices) else FloatArray(0)
        if (arrays and HAS_TANGENTS != 0) repeat(2) { readVectors(mesh, vertices) }
        var uvs = FloatArray(0)
        var set = 0
        while (set < MAX_UV_SETS && arrays and (HAS_UVS shl set) != 0) {
            mesh.skip(Int.SIZE_BYTES)
            val all = readVectors(mesh, vertices)
            if (set == 0) {
                val packed = FloatArray(vertices * 2)
                var dst = 0
                var src = 0
                for (v in 0 until vertices) {
                    packed[dst] = all[src]
                    packed[dst + 1] = all[src + 1]
                    dst += 2
                    src += VECTOR
                }
                uvs = packed
            }
            set++
        }
        return SppSceneMesh(name, material, positions, normals, uvs, readTriangles(mesh, vertices))
    }

    private fun readVectors(mesh: ByteReader, vertices: Int): FloatArray {
        if (mesh.u32() != vertices.toLong()) unreadable("The model of the project is damaged")
        return mesh.floats(vertices * VECTOR)
    }

    private fun readTriangles(mesh: ByteReader, vertices: Int): IntArray {
        val smallestFace = 2 * Int.SIZE_BYTES
        val faces = mesh.count(smallestFace)
        var out = IntArray(faces * CORNERS)
        var size = 0
        var scratch = IntArray(SCRATCH_CORNERS)
        repeat(faces) {
            mesh.skip(Int.SIZE_BYTES)
            val corners = mesh.count(Int.SIZE_BYTES)
            if (corners > scratch.size) scratch = IntArray(corners)
            for (c in 0 until corners) {
                val v = mesh.i32()
                if (v < 0 || v >= vertices) unreadable("The model of the project is damaged")
                scratch[c] = v
            }
            // Triangles are the rule. A larger face is cut into a fan, and points and lines have no surface.
            for (i in 2 until corners) {
                if (size + CORNERS > out.size) out = out.copyOf(out.size * 2)
                out[size++] = scratch[0]
                out[size++] = scratch[i - 1]
                out[size++] = scratch[i]
            }
        }
        return if (size == out.size) out else out.copyOf(size)
    }

    private fun readMaterial(material: ByteReader): SppSceneMaterial {
        var name = ""
        var id = 0L
        repeat(material.count(Long.SIZE_BYTES)) {
            val property = block(material)
            val key = readText(property)
            property.skip(MEANING_INDEX_AND_TYPE)
            val data = property.count(1)
            when {
                key == "?mat.name" -> name = readText(property)
                key == "\$mat.uid" && data == Long.SIZE_BYTES -> id = property.i64()
            }
        }
        return SppSceneMaterial(name, id)
    }

    companion object {
        private const val SIGNATURE = "ASSIMP.binary"
        private const val HEADER_SIZE = 512

        /** Behind the signature, two numbers for the version, the revision and the options. */
        private const val FLAGS_AT = 60
        private const val VECTOR = 3
        private const val MATRIX = 16
        private const val CORNERS = 3
        private const val SCRATCH_CORNERS = 8
        private const val VALUE_FLAG = 0
        private const val VALUE_FLOAT = 3
        private const val VALUE_VECTOR = 5
        private const val VALUE_MATRIX = 6
        private const val HAS_POSITIONS = 0x1
        private const val HAS_NORMALS = 0x2
        private const val HAS_TANGENTS = 0x4
        private const val HAS_UVS = 0x100
        private const val MAX_UV_SETS = 8
        private const val MEANING_INDEX_AND_TYPE = 12

        fun read(bytes: ByteArray): SppScene = SppSceneReader(ByteReader(bytes)).read()
    }
}
