package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.exchange.binary.ByteReader
import com.isycat.ditto3d.core.exchange.binary.UnreadableFileException
import com.isycat.ditto3d.core.exchange.binary.text
import com.isycat.ditto3d.core.exchange.binary.unreadable
import com.isycat.ditto3d.core.exchange.hdf5.Hdf5File
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedPainting
import com.isycat.ditto3d.core.painting.ImportedTextureSet
import com.isycat.ditto3d.core.painting.InvalidPainting
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingChannel.Standard
import com.isycat.ditto3d.core.painting.PaintingIssue
import com.isycat.ditto3d.core.painting.PaintingNote
import com.isycat.ditto3d.core.painting.PaintingReader

/**
 * Reads Substance 3D Painter projects. It is written only from the description of the format that belongs to MESH-HARD-14, so see
 * `docs/painting-import.md` before adding to it.
 */
object SppReader : PaintingReader {
    override val extensions: List<String> = listOf("spp")

    override suspend fun read(source: ProjectSource, name: String, progress: (Float) -> Unit): ImportedPainting {
        var file: Hdf5File? = null
        try {
            file = Hdf5File.open(source)
            return SppProject(file, progress).open()
        } catch (e: UnreadableFileException) {
            val version = file?.let { lastVersion(it) }
            val saved = if (version == null) "" else " It was last saved with version $version."
            throw InvalidPainting("$name can't be read. ${e.message}.$saved", e)
        }
    }

    private suspend fun lastVersion(file: Hdf5File): String? = try {
        file.read("projectsettings.ini")?.let { SppPropertyMap.read(it) }?.let { settings ->
            listOf("major", "minor", "patch").map { settings.int(".versionAtLastSave/$it") }.takeIf { null !in it }?.joinToString(".")
        }
    } catch (_: UnreadableFileException) {
        null
    }
}

private class SppProject(private val file: Hdf5File, private val progress: (Float) -> Unit) {
    private val notes = LinkedHashSet<PaintingNote>()
    private var scene: SppScene? = null
    private var surface: SppSurface? = null
    private var kernel: SppKernel? = null

    /** Whether green points down in the normals of the project, as in DirectX. */
    private var isGreenDown = false
    private val everyLayer = HashMap<Long, SppObject>()
    private val workshop = SppWorkshop()

    /** The folders with finished channels that no texture set has claimed yet. */
    private val folders = ArrayList<String>()

    suspend fun open(): ImportedPainting {
        var isDone = false
        try {
            return read().also { isDone = true }
        } finally {
            if (!isDone) kernel?.close()
        }
    }

    private suspend fun read(): ImportedPainting {
        val document = SppObjectReader.read(file.read("paint/document.bin") ?: unreadable("It has no layers"))
        val sets = document.root?.takeIf { it.className == SppNames.DOCUMENT }?.children("materials").orEmpty()
        if (sets.isEmpty()) unreadable("It has no texture sets")
        document.damage.forEach { notes += PaintingNote(PaintingIssue.Skipped, it.className.removePrefix("Data"), it.reason) }
        isGreenDown = document.root?.int("normalMapSyscoord") == 1
        sets.forEach { set -> set.children("stacks").forEach { number(it.child("stack")) } }
        progress(AFTER_LAYERS)
        scene = readScene()
        surface = scene?.let { SppSurface(SppTriangles(it)) }
        kernel = surface?.let { SppKernel.of(it) }
        progress(AFTER_MODEL)
        folders += file.list(CACHE)
        val names = uniqueNames(sets.map { it.text("sceneMaterialName")?.oneLine().orEmpty() })
        val slots = slotsOf(sets)
        val caches = foldersOf(sets, slots)
        val read = sets.mapIndexedNotNull { i, set ->
            progress(AFTER_MODEL + (1f - AFTER_MODEL) * i / sets.size)
            readSet(set, names[i], slots[i], caches[i])
        }
        if (read.isEmpty()) unreadable("Its texture sets are empty")
        val slotNames = scene?.materials.orEmpty().mapIndexed { slot, material ->
            val set = slots.indexOf(slot)
            if (set >= 0) names[set] else material.name.oneLine().ifEmpty { "Material ${slot + 1}" }
        }
        return ImportedPainting(
            scene?.takeIf {
                it.meshes.isNotEmpty()
            }?.toModel(slotNames),
            read,
            notes.toList(),
            onClose = { kernel?.close() },
        )
    }

    private fun number(stack: SppObject?) {
        for (layer in stack?.children("items").orEmpty()) {
            layer.long("uid")?.let { everyLayer[it] = layer }
            number(layer.child("subStack"))
        }
    }

    private suspend fun readScene(): SppScene? = try {
        file.read("paint/scene.assbin")?.let { SppSceneReader.read(it) }
    } catch (e: UnreadableFileException) {
        notes += PaintingNote(PaintingIssue.Skipped, "Model", e.message.orEmpty())
        null
    }

    private fun uniqueNames(names: List<String>): List<String> {
        val taken = HashSet<String>()
        return names.mapIndexed { i, name ->
            val base = name.ifEmpty { "Material ${i + 1}" }
            generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { taken.add(it) }
        }
    }

    /** Finds the material slot of each texture set: by its number, then by its name, and at last by being the only one left. */
    private fun slotsOf(sets: List<SppObject>): List<Int> {
        val materials = scene?.materials.orEmpty()
        val free = materials.indices.toMutableSet()
        val slots = IntArray(sets.size) { -1 }

        fun match(fits: (SppObject, SppSceneMaterial) -> Boolean) {
            for (i in sets.indices) {
                if (slots[i] >= 0) continue
                slots[i] = free.firstOrNull { fits(sets[i], materials[it]) }?.also { free -= it } ?: -1
            }
        }
        match { set, material -> material.id != 0L && material.id == set.long(SET_ID) }
        match { set, material -> material.name == set.text("sceneMaterialName") }
        if (free.size == 1 && slots.count { it < 0 } == 1) slots[slots.indexOf(-1)] = free.first()
        return slots.toList()
    }

    /** Where a texture set with this [slot] is painted. One that has none of its own is another paint for the only material. */
    private fun paintedSlot(slot: Int): Int = if (slot < 0 && scene?.materials?.size == 1) 0 else slot

    /** Finds the finished channels of each texture set in the same way. */
    private suspend fun foldersOf(sets: List<SppObject>, slots: List<Int>): List<String?> {
        val free = folders.filter { file.list("$CACHE/$it").isNotEmpty() }.toMutableList()
        val found = arrayOfNulls<String>(sets.size)
        for (i in sets.indices) {
            val ids = listOfNotNull(sets[i].long(SET_ID), scene?.materials?.getOrNull(slots[i])?.id).filter { it != 0L }
            found[i] = ids.map { it.toULong().toString() }.firstOrNull { it in free }?.also { free -= it }
        }
        if (free.size == 1 && found.count { it == null } == 1) found[found.indexOf(null)] = free.first()
        return found.toList()
    }

    private suspend fun readSet(set: SppObject, name: String, slot: Int, folder: String?): ImportedTextureSet? {
        val stacks = set.children("stacks")
        val stack = stacks.firstOrNull() ?: return null
        if (stacks.size > 1) notes += PaintingNote(PaintingIssue.Skipped, name, "Material layering", name)
        if (set.flag("useUVTiles") == true) notes += PaintingNote(PaintingIssue.Skipped, name, "UV tiles", name)
        val channels = SppChannel.readAll(stack, isGreenDown)
        val finished = folder?.let { finishedChannels("$CACHE/$it", channels) }.orEmpty()
        val sizes = set.ints("resolutionLog2")
        val first = finished.values.firstOrNull()
        val width = first?.width ?: (1 shl (sizes?.getOrNull(0) ?: DEFAULT_SIZE).coerceIn(0, MAX_SIZE))
        val height = first?.height ?: (1 shl (sizes?.getOrNull(1) ?: DEFAULT_SIZE).coerceIn(0, MAX_SIZE))
        val place = SppWorkplace(
            file,
            surface,
            SppTexture(paintedSlot(slot), minOf(width, MAX_PAINTED), minOf(height, MAX_PAINTED)),
            finished,
            SppAnchors(channels, stack.child("stack")),
            workshop = workshop,
            kernel = kernel,
        )
        val reader = SppLayers(place, channels, name, notes, everyLayer)
        reader.guess(stack.child("stack"))
        val layers = reader.read(stack.child("stack"))
        val merged = channels.mapNotNull { channel -> finished[channel.bit]?.let { channel.target to it } }.toMap()
        if (merged.isEmpty() && layers.isEmpty()) return null
        val isWhole = layers.isEmpty() || layers.any { it.covers(Standard.BaseColor) }
        return ImportedTextureSet(
            name,
            width,
            height,
            merged,
            layers,
            unpainted = unpainted(channels, layers),
            heightReach = HEIGHT_REACH,
            layersShowLess = !isWhole && reader.showLess(stack.child("stack")),
        )
    }

    /** What shows below the layers, without the channels that the lowest layer covers everywhere or that start at 0 in ditto3D too. */
    private fun unpainted(channels: List<SppChannel>, layers: List<ImportedLayer>): Map<PaintingChannel, Float> {
        val lowest = layers.firstOrNull() ?: return emptyMap()
        return channels
            .filter { it.target == Standard.Roughness || it.target is PaintingChannel.Custom }
            .filterNot { lowest.covers(it.target) }
            .associate { it.target to it.toTarget(it.unpainted(0), 0) }
            .filterValues { it != 0f }
    }

    private fun ImportedLayer.covers(channel: PaintingChannel): Boolean {
        val own = channels[channel] ?: return false
        val isWhole = visible && mask == null && content is LayerContent.Fill && opacity == 1f
        return isWhole && (own.blend ?: blend) == PaintBlendMode.Normal && (own.opacity ?: 1f) == 1f
    }

    /** Only the channels that the list beside them names belong to the set. Others are left from earlier. */
    private suspend fun finishedChannels(folder: String, channels: List<SppChannel>): Map<Long, SppFinishedChannel> {
        val path = file.list(folder).firstOrNull()?.let { "$folder/$it" } ?: return emptyMap()
        val listed = file.read("$path/list")?.let { readList(it) } ?: return emptyMap()
        val found = LinkedHashMap<Long, SppFinishedChannel>()
        for (channel in channels) {
            if (channel.bit !in listed) continue
            try {
                SppFinishedChannel.open(file, "$path/${channel.bit}", channel)?.let { found[channel.bit] = it }
            } catch (_: UnreadableFileException) {
                notes += PaintingNote(PaintingIssue.Skipped, channel.target.toString(), "Finished channel")
            }
        }
        return found
    }

    private fun readList(bytes: ByteArray): Set<Long> {
        val beforeBit = 12
        val entry = beforeBit + Long.SIZE_BYTES
        val input = ByteReader(bytes, bigEndian = true)
        val bits = HashSet<Long>()
        while (input.remaining >= entry) {
            input.skip(beforeBit)
            bits += input.i64()
        }
        return bits
    }

    private companion object {
        const val CACHE = "texture-cache"
        const val SET_ID = "sceneMaterialUID"

        /** Measured from the bumps of a finished texture. */
        const val HEIGHT_REACH = 0.01f
        const val AFTER_LAYERS = 0.5f
        const val AFTER_MODEL = 0.7f
        const val DEFAULT_SIZE = 10
        const val MAX_SIZE = 13

        /** Larger textures are painted at this size, because every layer needs several numbers for each pixel. */
        const val MAX_PAINTED = 4_096
    }
}
