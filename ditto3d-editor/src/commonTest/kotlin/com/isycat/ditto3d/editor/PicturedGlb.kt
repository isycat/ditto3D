package com.isycat.ditto3d.editor

private const val GLB_MAGIC = 0x46546C67
private const val JSON_CHUNK = 0x4E4F534A
private const val BINARY_CHUNK = 0x004E4942
private const val VERSION = 2
private const val HEADERS = 28

/** A `.glb` file of two triangles whose materials are the JSON objects [first] and [second], with [pictures] inside. */
internal fun picturedGlb(first: String, second: String, pictures: List<ByteArray>): ByteArray {
    val binary = ArrayList<Byte>()
    val views = ArrayList<String>()
    fun view(bytes: List<Byte>) {
        views += """{"buffer":0,"byteOffset":${binary.size},"byteLength":${bytes.size}}"""
        binary += bytes
        while (binary.size % Int.SIZE_BYTES != 0) binary += 0
    }
    fun floats(vararg values: Float) = values.flatMap { bytesOf(it.toRawBits()) }
    view(floats(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f))
    view(floats(2f, 0f, 0f, 3f, 0f, 0f, 2f, 1f, 0f))
    view(floats(0f, 0f, 1f, 0f, 0f, 1f))
    pictures.forEach { view(it.asList()) }
    val images = pictures.indices.joinToString { """{"bufferView":${it + 3},"mimeType":"image/png"}""" }
    val textures = pictures.indices.joinToString { """{"source":$it}""" }
    fun primitive(index: Int) = """{"attributes":{"POSITION":$index,"TEXCOORD_0":2},"material":$index}"""
    val json = """
        {"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],
        "meshes":[{"primitives":[${primitive(0)},${primitive(1)}]}],
        "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},
        {"bufferView":1,"componentType":5126,"count":3,"type":"VEC3"},
        {"bufferView":2,"componentType":5126,"count":3,"type":"VEC2"}],
        "materials":[$first,$second],"images":[$images],"textures":[$textures],
        "bufferViews":[${views.joinToString()}],"buffers":[{"byteLength":${binary.size}}]}
    """.trimIndent().encodeToByteArray().toMutableList()
    while (json.size % Int.SIZE_BYTES != 0) json += ' '.code.toByte()
    val header = listOf(GLB_MAGIC, VERSION, HEADERS + json.size + binary.size, json.size, JSON_CHUNK).flatMap(::bytesOf)
    return (header + json + listOf(binary.size, BINARY_CHUNK).flatMap(::bytesOf) + binary).toByteArray()
}

private fun bytesOf(value: Int) = List(Int.SIZE_BYTES) { (value shr it * Byte.SIZE_BITS).toByte() }
