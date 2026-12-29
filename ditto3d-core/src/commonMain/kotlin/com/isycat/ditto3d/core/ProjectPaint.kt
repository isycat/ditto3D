package com.isycat.ditto3d.core

import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * One set of paint layers. The ordinal [mesh] is the kernel archive order: runtime mesh IDs can change on import. The layers are for one
 * material [slot] in one [look] of the mesh, or for all of its materials. Files from before looks have only the latter.
 */
@Serializable
data class ProjectLayerInfo(
    val mesh: Int,
    val length: Long,
    val fills: Map<Int, FillLayerConfig>,
    val slot: Int? = null,
    val look: Int = 0,
)

/** For each material of a mesh, the textures that it came with, in a [look] that is not the one that shows. */
@Serializable
data class SavedLookTextures(val mesh: Int, val look: Int, val slots: List<SavedTextureSet>)

@Serializable
data class SavedModifierSlot(
    val kind: Int,
    val enabled: Boolean = true,
    val collapsed: Boolean = false,
    val params: List<Float> = emptyList(),
    /** The ordinal of the mesh that a Shrinkwrap wraps onto. */
    val target: Int? = null,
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

/** The text of a `.dittomat` that the scene's fills link to, so they stay editable on any machine. */
@Serializable
data class SavedMaterial(val id: String, val name: String, val source: String)

/** A bone as the outliner shows it. [id] is its place in the kernel's skeleton, which also keeps the bones that were deleted. */
@Serializable
data class SavedBone(
    val id: Int,
    val name: String,
    val parent: Int = -1,
    val head: Vec3 = Vec3.ZERO,
    val tail: Vec3 = Vec3.UNIT_Y,
    /** Pitch, yaw and roll of its pose, in degrees. */
    val pose: Vec3 = Vec3.ZERO,
    val restRoll: Float = 0f,
)

/** The bones of a skeleton object. [ordinal] is its place among the skeletons in the kernel's part of the file. */
@Serializable
data class SavedSkeleton(val ordinal: Int, val bones: List<SavedBone> = emptyList())

/** A picture that came with a model, as it was on disk. */
@Serializable
data class SavedPicture(val name: String, val length: Long)

/** The textures of a material, each named by its place among the pictures of the project. */
@Serializable
data class SavedTextureSet(
    val baseColor: Int? = null,
    val aorm: Int? = null,
    val emissive: Int? = null,
    val normal: Int? = null,
    val openPbr: Int? = null,
) {
    internal val pictures: List<Int> get() = listOfNotNull(baseColor, aorm, emissive, normal, openPbr)
}

/** An object of the outliner. Other objects are named by their place in the list, and meshes by their ordinal. */
@Serializable
data class SavedObject(
    val name: String,
    val kind: SceneObjectKind = SceneObjectKind.Mesh,
    val mesh: Int? = null,
    val parent: Int? = null,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val collapsed: Boolean = false,
    val location: Vec3 = Vec3.ZERO,
    val rotationDeg: Vec3 = Vec3.ZERO,
    val scale: Vec3 = Vec3.ONE,
    val bounds: BoundingBox = BoundingBox.UNIT,
    val construction: ConstructionData? = null,
    /** What a skeleton is attached to. */
    val target: Int? = null,
    val detached: Boolean = false,
    val skeleton: SavedSkeleton? = null,
    val looks: List<PaintLook> = emptyList(),
    val look: Int = 0,
)

/** The settings of a project. Files from before these were saved have none, which gives the usual ones. */
@Serializable
data class SavedProjectSettings(
    val project: ProjectSettingsState = ProjectSettingsState(),
    val udimTiles: Int = UvPreferencesState().udimTiles,
    val seamBlendPx: Int = PaintBrushState().seamBlendPx,
)

/** A project from a later version of ditto3D, in a [format] that this one doesn't know. */
class NewerProjectException(val format: Int) : Exception("Project format $format is newer than ${ProjectPaint.FORMAT}")

/**
 * The [ProjectPaint.FORMAT] of the version that saved a project. It is read before the rest, because nothing else in a newer project has
 * to make sense here. Files from before 28 December 2026 have none.
 */
@Serializable
private data class ProjectFormat(val format: Int = 0)

/**
 * What a project holds beside the meshes and skeletons, which the kernel writes. It stands at the end of the file, as text, behind
 * the [pictures] and then the paint in the order of [stacks]. A file without paint, objects or anything else in here has none.
 */
@Serializable
data class ProjectPaint(
    val stacks: List<ProjectLayerInfo> = emptyList(),
    val channels: List<String> = emptyList(),
    val modifiers: Map<Int, List<SavedModifierSlot>> = emptyMap(),
    val geoGraph: SavedGeoNodesGraph? = null,
    val materials: List<SavedMaterial> = emptyList(),
    /** In the order of the outliner. Files from before December 2026 have none, and show each mesh as an object. */
    val objects: List<SavedObject> = emptyList(),
    val organic: Map<Int, OrganicObjectData> = emptyMap(),
    /** The names given to the face groups of a mesh. */
    val faceGroupNames: Map<Int, Map<Int, String>> = emptyMap(),
    val pictures: List<SavedPicture> = emptyList(),
    /** For each material of a mesh that still shows them, the textures that it came with. */
    val textures: Map<Int, List<SavedTextureSet>> = emptyMap(),
    /** The [textures] of the looks that don't show. */
    val lookTextures: List<SavedLookTextures> = emptyList(),
    val settings: SavedProjectSettings = SavedProjectSettings(),
) {
    /** The bytes that follow the paint. */
    fun tail(): ByteArray {
        val fields = codec.encodeToJsonElement(this).jsonObject + ("format" to JsonPrimitive(FORMAT))
        val index = JsonObject(fields).toString().encodeToByteArray()
        val out = index.copyOf(index.size + FOOTER)
        repeat(Int.SIZE_BYTES) { out[index.size + it] = (index.size ushr (it * Byte.SIZE_BITS)).toByte() }
        magic.copyInto(out, index.size + Int.SIZE_BYTES)
        return out
    }

    companion object {
        /**
         * The version of the whole file, with the kernel's meshes and paint in it. Raise it with every change that makes files which
         * older versions can't open, also when only the kernel changed. They then say that the file is newer.
         */
        const val FORMAT = 1

        private val codec = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
        private val magic = "D3DPAINT".encodeToByteArray()
        private const val FOOTER = 12
        private const val HEADER = 16
        private const val MASK = 255

        /** Null when [source] is a plain scene without this. */
        suspend fun read(source: ProjectSource): PaintedScene? {
            val end = source.size - FOOTER
            if (end < HEADER) return null
            val length = indexLength(source.read(end, FOOTER)) ?: return null
            check(length in 1..(end - HEADER))
            return decode(source.read(end - length, length), end - length)
        }

        private fun indexLength(footer: ByteArray): Int? {
            if (!magic.indices.all { footer[Int.SIZE_BYTES + it] == magic[it] }) return null
            var length = 0
            repeat(Int.SIZE_BYTES) { length = length or ((footer[it].toInt() and MASK) shl (it * Byte.SIZE_BITS)) }
            return length
        }

        private fun check(fits: Boolean) {
            if (!fits) throw UnreadableFileException("The index of the project is damaged")
        }

        private fun decode(text: ByteArray, at: Long): PaintedScene {
            val json = text.decodeToString(throwOnInvalidSequence = true)
            val format = codec.decodeFromString<ProjectFormat>(json).format
            if (format > FORMAT) throw NewerProjectException(format)
            val index = codec.decodeFromString<ProjectPaint>(json)
            check(index.stacks.all { it.mesh >= 0 && it.length > 0 })
            check(index.stacks.distinctBy { Triple(it.mesh, it.slot, it.look) }.size == index.stacks.size)
            check(index.modifiers.keys.all { it >= 0 })
            check(index.pictures.all { it.length in 1..Int.MAX_VALUE })
            val textures = index.textures.values.flatten() + index.lookTextures.flatMap { it.slots }
            check(textures.all { set -> set.pictures.all { it in index.pictures.indices } })
            val start = at - index.stacks.sumOf { it.length } - index.pictures.sumOf { it.length }
            check(start >= HEADER)
            return PaintedScene(index, start)
        }
    }
}

/** The pictures start at [offset], where the kernel's part of the file ends. */
data class PaintedScene(val index: ProjectPaint, val offset: Long) {
    /** Where the paint starts. */
    val stacksOffset: Long get() = offset + index.pictures.sumOf { it.length }
}
