package com.isycat.ditto3d.editor

private const val FBX_VERSION = 7400
private const val HEADER = 13

/**
 * An FBX file of two boxes side by side along X with a material each: the only format whose importer gives faces their materials.
 * Their UVs lie on the same place, or next to each other. [colours] has the linear numbers that a material gives by name.
 * With [sameCorners] the second box is a shell on the first: each face is there twice in a row, on the same points.
 */
internal fun twoMaterialBoxes(
    sameUvs: Boolean,
    names: List<String> = listOf("Material 0", "Material 1"),
    colours: List<Map<String, List<Double>>> = listOf(emptyMap(), emptyMap()),
    sameCorners: Boolean = false,
): ByteArray {
    val points = ArrayList<Double>()
    val corners = ArrayList<Int>()
    val uvs = ArrayList<Double>()
    val materials = ArrayList<Int>()
    val faces =
        listOf(listOf(4, 5, 7, 6), listOf(1, 0, 2, 3), listOf(5, 1, 3, 7), listOf(0, 4, 6, 2), listOf(6, 7, 3, 2), listOf(0, 1, 5, 4))
    for (box in 0..1) {
        for (corner in 0 until 8) {
            points += listOf((corner and 1) - 1.1 + 1.2 * box, (corner shr 1 and 1) - 0.5, (corner shr 2 and 1) - 0.5)
        }
    }
    val eachBox = listOf(0, 1).flatMap { box -> faces.map { box to it } }
    val sides = if (sameCorners) eachBox.sortedBy { (_, face) -> faces.indexOf(face) } else eachBox
    for ((box, face) in sides) {
        val left = if (sameUvs) 0.05 else 0.05 + 0.5 * box
        val first = if (sameCorners) 0 else 8 * box
        // The last corner of a face is stored inverted.
        corners += face.mapIndexed { i, corner -> (corner + first).let { if (i == face.lastIndex) it.inv() else it } }
        uvs += listOf(left, 0.05, left + 0.4, 0.05, left + 0.4, 0.95, left, 0.95)
        materials += box
    }
    val geometry = FbxNode(
        "Geometry",
        listOf(1, "Boxes", "Mesh"),
        listOf(
            FbxNode("Vertices", listOf(points.toDoubleArray())),
            FbxNode("PolygonVertexIndex", listOf(corners.toIntArray())),
            FbxNode(
                "LayerElementUV",
                listOf(0),
                listOf(
                    FbxNode("MappingInformationType", listOf("ByPolygonVertex")),
                    FbxNode("ReferenceInformationType", listOf("Direct")),
                    FbxNode("UV", listOf(uvs.toDoubleArray())),
                ),
            ),
            FbxNode(
                "LayerElementMaterial",
                listOf(0),
                listOf(
                    FbxNode("MappingInformationType", listOf("ByPolygon")),
                    FbxNode("Materials", listOf(materials.toIntArray())),
                ),
            ),
        ),
    )
    val named = List(2) { index ->
        val given = colours[index].map { (name, numbers) -> FbxNode("P", listOf(name, "", "", "A") + numbers) }
        FbxNode("Material", listOf(2 + index, names[index], ""), listOf(FbxNode("Properties70", emptyList(), given)))
    }
    val file = LittleEndian()
    file.text("Kaydara FBX Binary  ")
    file.bytes += listOf(0, 0x1A, 0)
    file.int(FBX_VERSION)
    FbxNode("Objects", emptyList(), named + geometry).write(file)
    file.bytes += List(HEADER) { 0 }
    return file.bytes.toByteArray()
}

private class LittleEndian {
    val bytes = ArrayList<Byte>()

    fun int(value: Int) = repeat(Int.SIZE_BYTES) { bytes += (value shr it * Byte.SIZE_BITS).toByte() }

    fun double(value: Double) = value.toRawBits().let { bits ->
        repeat(Long.SIZE_BYTES) { bytes += (bits shr it * Byte.SIZE_BITS).toByte() }
    }

    fun text(value: String) {
        bytes += value.encodeToByteArray().asList()
    }

    /** An array that is not compressed. */
    fun array(count: Int, size: Int) {
        int(count)
        int(0)
        int(count * size)
    }
}

private class FbxNode(val name: String, val properties: List<Any>, val children: List<FbxNode> = emptyList()) {
    private fun LittleEndian.property(value: Any) {
        when (value) {
            is Int -> {
                text("I")
                int(value)
            }
            is Double -> {
                text("D")
                double(value)
            }
            is String -> {
                text("S")
                int(value.length)
                text(value)
            }
            is IntArray -> {
                text("i")
                array(value.size, Int.SIZE_BYTES)
                value.forEach(::int)
            }
            is DoubleArray -> {
                text("d")
                array(value.size, Double.SIZE_BYTES)
                value.forEach(::double)
            }
        }
    }

    private fun size(): Int = LittleEndian().also { write(it, start = 0) }.bytes.size

    fun write(file: LittleEndian, start: Int = file.bytes.size) {
        val stored = LittleEndian().apply { properties.forEach { property(it) } }.bytes
        val inside = if (children.isEmpty()) 0 else children.sumOf { it.size() } + HEADER
        file.int(start + HEADER + name.length + stored.size + inside)
        file.int(properties.size)
        file.int(stored.size)
        file.bytes += name.length.toByte()
        file.text(name)
        file.bytes += stored
        var at = start + HEADER + name.length + stored.size
        for (child in children) {
            child.write(file, at)
            at += child.size()
        }
        if (children.isNotEmpty()) file.bytes += List(HEADER) { 0 }
    }
}
