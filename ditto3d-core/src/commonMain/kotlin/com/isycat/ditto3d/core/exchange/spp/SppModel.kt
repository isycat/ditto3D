package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.painting.PaintingModel

/** The numbers of a place, and the corners of a triangle. */
private const val VECTOR = 3

/**
 * Writes the model of a project as an OBJ file, back in its own place and size. [slotNames] has the name of each material slot. All
 * meshes make up one object, since strokes on one of them are held up by the others.
 */
internal fun SppScene.toModel(slotNames: List<String>): PaintingModel {
    val out = StringBuilder()
    var first = 1
    var firstUv = 1
    var firstNormal = 1
    val name = meshes.firstOrNull()?.name.orEmpty().oneLine().ifEmpty { "Mesh" }
    out.append("o ").append(name).append('\n')
    for (mesh in meshes) {
        for (i in mesh.positions.indices step VECTOR) {
            out.append('v')
            repeat(VECTOR) { out.append(' ').append(mesh.positions[i + it] * radius + center[it]) }
            out.append('\n')
        }
        for (i in mesh.uvs.indices step 2) out.append("vt ").append(mesh.uvs[i]).append(' ').append(mesh.uvs[i + 1]).append('\n')
        for (i in mesh.normals.indices step VECTOR) {
            out.append(
                "vn ",
            ).append(mesh.normals[i]).append(' ').append(mesh.normals[i + 1]).append(' ').append(mesh.normals[i + 2]).append('\n')
        }
        out.append("usemtl ").append(slotNames.getOrElse(mesh.material) { "Material" }).append('\n')
        for (i in mesh.triangles.indices step VECTOR) {
            out.append('f')
            repeat(VECTOR) {
                val vertex = mesh.triangles[i + it]
                out.append(' ').append(vertex + first).append('/')
                if (mesh.uvs.isNotEmpty()) out.append(vertex + firstUv)
                if (mesh.normals.isNotEmpty()) out.append('/').append(vertex + firstNormal)
            }
            out.append('\n')
        }
        first += mesh.positions.size / VECTOR
        firstUv += mesh.uvs.size / 2
        firstNormal += mesh.normals.size / VECTOR
    }
    return PaintingModel("obj", out.toString().encodeToByteArray())
}

/** Names stand on a line of their own in an OBJ file. */
internal fun String.oneLine(): String = map { if (it < ' ') ' ' else it }.joinToString("").trim()
