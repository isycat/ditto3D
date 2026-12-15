package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The ordinal is the kernel archive order. Runtime mesh IDs can change on import. */
@Serializable
data class ProjectLayerInfo(val mesh: Int, val length: Int, val fills: Map<Int, FillLayerConfig>)

@Serializable
data class SavedModifierSlot(
    val kind: Int,
    val enabled: Boolean = true,
    val collapsed: Boolean = false,
    val params: List<Float> = emptyList(),
)

@Serializable
data class SavedGeoNode(
    val id: Int,
    val kind: Int,
    val x: Float,
    val y: Float,
    val in0: Int? = null,
    val in1: Int? = null,
    val params: List<Float> = emptyList(),
)

@Serializable
data class SavedGeoNodesGraph(
    val nodes: List<SavedGeoNode>,
    val outputNodeId: Int? = null,
    val selectedNodeId: Int? = null,
    val targetMeshOrdinal: Int? = null,
    val nextNodeId: Int = 1,
    val outputX: Float = 0f,
    val outputY: Float = 0f,
    val autoEvaluate: Boolean = true,
)

@Serializable
data class ProjectPaint(
    val stacks: List<ProjectLayerInfo>,
    val channels: List<String>,
    val modifiers: Map<Int, List<SavedModifierSlot>> = emptyMap(),
    val geoGraph: SavedGeoNodesGraph? = null,
) {
    fun append(scene: ByteArray, payloads: List<ByteArray>): ByteArray {
        val noPaint = stacks.isEmpty() && channels.isEmpty()
        if (noPaint && modifiers.isEmpty() && geoGraph == null) return scene
        require(stacks.map { it.length } == payloads.map { it.size })
        val index = codec.encodeToString(this).encodeToByteArray()
        val size = scene.size.toLong() + payloads.sumOf { it.size.toLong() } + index.size + FOOTER
        require(size <= Int.MAX_VALUE)
        val out = scene.copyOf(size.toInt())
        var offset = scene.size
        for (payload in payloads) {
            payload.copyInto(out, offset)
            offset += payload.size
        }
        index.copyInto(out, offset)
        offset += index.size
        repeat(Int.SIZE_BYTES) { out[offset++] = (index.size ushr (it * Byte.SIZE_BITS)).toByte() }
        magic.copyInto(out, offset)
        return out
    }

    companion object {
        private val codec = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
        private val magic = "D3DPAINT".encodeToByteArray()
        private const val FOOTER = 12
        private const val HEADER = 16
        private const val MASK = 255

        /** Native D3D1 readers stop after the mesh and skeleton records. The optional footer indexes paint, modifiers, and nodes after them. */
        fun read(bytes: ByteArray): PaintedScene? {
            val end = bytes.size - FOOTER
            if (end < HEADER || !magic.indices.all { bytes[end + Int.SIZE_BYTES + it] == magic[it] }) return null
            var length = 0
            repeat(Int.SIZE_BYTES) { length = length or ((bytes[end + it].toInt() and MASK) shl (it * Byte.SIZE_BITS)) }
            require(length in 1..(end - HEADER))
            val index = codec.decodeFromString<ProjectPaint>(bytes.decodeToString(end - length, end, throwOnInvalidSequence = true))
            require(index.stacks.all { it.mesh >= 0 && it.length > 0 })
            require(index.stacks.distinctBy { it.mesh }.size == index.stacks.size)
            require(index.modifiers.keys.all { it >= 0 })
            val start = end - length - index.stacks.sumOf { it.length.toLong() }
            require(start >= HEADER)
            return PaintedScene(index, start.toInt())
        }
    }
}

data class PaintedScene(val index: ProjectPaint, val offset: Int)
