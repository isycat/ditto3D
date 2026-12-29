package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ChannelDataFormat
import com.isycat.ditto3d.core.PaintLook
import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.SceneFileContents
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.painting.ImportedLayer
import com.isycat.ditto3d.core.painting.ImportedPainting
import com.isycat.ditto3d.core.painting.ImportedTextureSet
import com.isycat.ditto3d.core.painting.InvalidPainting
import com.isycat.ditto3d.core.painting.LayerContent
import com.isycat.ditto3d.core.painting.PaintingChannel
import com.isycat.ditto3d.core.painting.PaintingIssue
import com.isycat.ditto3d.core.painting.PaintingNote
import com.isycat.ditto3d.core.painting.PaintingReader
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Reads a project of another painting program, and adds its model with all of its layers to the scene. */
internal suspend fun SceneEditorDocument.importPainting(reader: PaintingReader, name: String, source: ProjectSource): PaintingReport {
    val running = Ditto3dStrings.statusImportingFile(name)
    announceRunning(running, share = 0f)
    val painting = withContext(Dispatchers.Default) {
        reader.read(source, name) { announceRunning(running, share = it * READING_SHARE) }
    }
    return addPainting(name, painting) { done -> announceRunning(running, share = READING_SHARE + done * (1 - READING_SHARE)) }
}

/** Reading a project takes less time than its layers, whose pictures are only loaded for them. */
private const val READING_SHARE = 0.25f

/** A project can have many texture sets, which all come in at once. One can be made larger afterwards. */
private const val LARGEST_SET = 4096

/** Adds [painting] and shows it. Its hidden layers get their paint after that, and then it is closed. */
internal suspend fun SceneEditorDocument.addPainting(
    name: String,
    painting: ImportedPainting,
    progress: (Float) -> Unit = {},
): PaintingReport {
    var isShown = false
    try {
        val import = showPainting(name, painting, progress)
        isShown = true
        projectLayers.hiddenPaint.start(import.unpainted, painting::close)
        return PaintingReport(import.looksDifferent, import.showingFinished, import.withoutPlace, import.notes)
    } finally {
        if (!isShown) painting.close()
    }
}

private suspend fun SceneEditorDocument.showPainting(name: String, painting: ImportedPainting, progress: (Float) -> Unit): PaintingImport {
    val model = painting.model ?: throw InvalidPainting(Ditto3dStrings.importPaintingWithoutModel())
    val contents = sceneFiles.readSceneFile(model.extension.lowercase(), model.bytes)
    // The height of a painting makes bumps, and was never meant to change the shape of its model.
    if (texturesByMesh.isEmpty()) state = state.copy(projectSettings = state.projectSettings.copy(heightMovesSurface = false))
    // Materials that nothing is painted on look as the model says.
    showImportedTextures(contents.meshes, sourcePath = null)
    val plain = contents.meshes.associate { it.id to texturesByMesh[it.id].orEmpty() }
    val import = PaintingImport(this, painting, progress)
    val objects = import.paint(importedObjects(name, contents).withPaintSlots(contents.meshes), contents)
    for (info in objects) {
        val others = info.looks.drop(1).flatMap { info.setsIn(it.id) }.filterNot { projectLayers.hasLayers(it) }
        projectLayers.restTextures(others, plain[info.id].orEmpty())
    }
    showImportedObjects(objects)
    for ((set, textures) in import.shown) projectLayers.attachTexture(set, textures)
    return import
}

/** Turns the texture sets of a [painting] into the layers of new meshes. */
private class PaintingImport(
    private val doc: SceneEditorDocument,
    private val painting: ImportedPainting,
    private val progress: (Float) -> Unit,
) {
    private val paint = doc.projectLayers
    val notes = painting.notes.toMutableList()
    var looksDifferent = false
        private set

    /** The materials whose finished textures cover the layers. */
    val showingFinished = LinkedHashSet<String>()

    /** The materials of texture sets that the model has no place for. */
    val withoutPlace = LinkedHashSet<String>()

    /** The hidden layers that still need their paint. */
    val unpainted = ArrayList<UnpaintedLayer>()

    /** The textures of the sets that show on the meshes. */
    val shown = LinkedHashMap<PaintSet, PbrTextureSet>()
    private val customNames = painting.sets.flatMap { it.channels }.filterIsInstance<PaintingChannel.Custom>().toSet()
        .associateWith(::register)
    private var steps = 0
    private var done = 0

    /** Returns [objects] with the looks that the painting has. */
    suspend fun paint(objects: List<SceneObjectInfo>, contents: SceneFileContents): List<SceneObjectInfo> {
        val main = mainMaterial(contents)
        // Sets that nothing was painted in don't become looks of their own.
        val sets = painting.sets.filter { main == null || it.material == main || it.layers.isNotEmpty() }
            .associateWith { it.lookBeside(main) }
        val names = sets.values.filterNotNull().distinct()
        val looks = if (names.isEmpty()) emptyList() else (listOf(Ditto3dStrings.paintLook() + " 1") + names).mapIndexed(::PaintLook)
        paint.lastLook = maxOf(paint.lastLook, looks.size - 1)
        val places = sets.flatMap { (set, look) ->
            placesOf(set, main, contents).map { it.copy(look = names.indexOf(look) + 1) to set }
        }
        for (set in painting.sets.toSet() - places.map { it.second }.toSet()) if (set.layers.isNotEmpty()) withoutPlace += set.material
        steps = places.sumOf { (_, set) -> set.layers.sumOf { it.count } + 1 }
        for ((place, set) in places) {
            val textures = fill(place, set)
            if (place.look == 0) shown[place] = textures else paint.dropTextures(place)
        }
        val painted = places.mapTo(HashSet()) { it.first.mesh }
        return objects.map { if (it.id in painted) it.copy(looks = looks) else it }
    }

    /**
     * The texture set that a model with a single material shows. It needs no name for that material. Null for a model with
     * several, where each set has its own place.
     */
    private fun mainMaterial(contents: SceneFileContents): String? {
        val onModel = contents.meshes.flatMap { it.materialNames }.distinct()
        if (onModel.size > 1) return null
        val materials = painting.sets.map { it.material }
        return onModel.firstOrNull { it in materials } ?: materials.first()
    }

    /** The look that shows this set. Paint for another material than [main] is another look of a model that has just this one. */
    private fun ImportedTextureSet.lookBeside(main: String?): String? =
        if (main == null || material == main) look else listOfNotNull(material, look).joinToString(" ")

    /** Where [set] goes on the model. */
    private fun placesOf(set: ImportedTextureSet, main: String?, contents: SceneFileContents): List<PaintSet> = when {
        main != null -> contents.meshes.map { PaintSet(it.id) }
        else -> contents.meshes.flatMap { mesh ->
            val slots = mesh.materialNames.indices.filter { mesh.materialNames[it] == set.material }
            if (mesh.materialNames.size > 1) slots.map { PaintSet(mesh.id, it) } else slots.map { PaintSet(mesh.id) }
        }
    }

    private suspend fun fill(place: PaintSet, imported: ImportedTextureSet): PbrTextureSet {
        paint.beginPaintEdit(place, create = true)
        try {
            val before = paint.readLayers(place)
            val size = maxOf(imported.width, imported.height).coerceAtMost(LARGEST_SET)
            val (_, resized) = paint.resizeStack(place, size)
            val tile = resized.baseColor?.let { it.width / resized.udimCols } ?: size
            imported.heightReach?.let { paint.applyEdit(place, LayerEdit.HeightStrength(it * tile / REACH_OF_STRENGTH)) }
            for (name in customNames.values) paint.applyEdit(place, LayerEdit.CustomChannel(name))
            val canvas = PaintingCanvas(place, tile, resized.udimCols, resized.udimRows)
            val layers = PaintingLayers(paint, canvas, customNames, imported.material, ::step)
            addLayers(layers, imported, isFullSize = tile >= maxOf(imported.width, imported.height))
            unpainted += layers.unpainted
            for (layer in before) paint.applyEdit(place, LayerEdit.Remove(layer.id))
            paint.fills.change { fills -> fills - before.map { place to it.id }.toSet() }
            return paint.readStack(place).second.also { step() }
        } finally {
            withContext(NonCancellable) { paint.endPaintEdit(place, always = false) }
        }
    }

    private suspend fun addLayers(layers: PaintingLayers, imported: ImportedTextureSet, isFullSize: Boolean) {
        if (imported.layers.isNotEmpty()) {
            if (imported.unpainted.isNotEmpty()) layers.addValues(Ditto3dStrings.importPaintingUnpainted(), imported.unpainted)
        }
        val separate = layers.add(imported.layers)
        notes += layers.notes
        val exact = painting.isExact(imported) && layers.notes.isEmpty() && isFullSize
        if (imported.merged.isNotEmpty() && !(exact && separate.isNotEmpty())) {
            when {
                separate.isEmpty() -> Unit
                imported.layersShowLess -> showingFinished += imported.material
                else -> looksDifferent = true
            }
            val isOnTop = separate.isEmpty() || imported.layersShowLess
            layers.addMerged(Ditto3dStrings.importPaintingMerged(), imported.merged, visible = isOnTop)
        }
    }

    private fun step() {
        done++
        progress((done.toFloat() / steps).coerceAtMost(1f))
    }

    /** Adds a custom channel to the project, or finds the one with its name. */
    private fun register(channel: PaintingChannel.Custom): String {
        val settings = doc.state.projectSettings
        val taken = settings.channels.filter { it.builtIn }.map { it.name.lowercase() }
        val name = channel.name.trim().let { if (it.lowercase() in taken) "$it 2" else it }
        val format = if (channel.components == 1) ChannelDataFormat.L16F else ChannelDataFormat.Rgb16F
        doc.state = doc.state.copy(projectSettings = settings.withAddedCustomChannel(name, format))
        return doc.state.projectSettings.customChannels().first { it.name.equals(name, ignoreCase = true) }.name
    }
}

/** With a bump strength of 1, a full height stands out by this many texels. */
private const val REACH_OF_STRENGTH = 32f

private val ImportedLayer.count: Int get() = 1 + ((content as? LayerContent.Group)?.layers?.sumOf { it.count } ?: 0)

/** Every channel that a texture set has something for. */
private val ImportedTextureSet.channels: Set<PaintingChannel> get() = merged.keys + unpainted.keys + layers.flatMap { it.allChannels }

private val ImportedLayer.allChannels: Set<PaintingChannel>
    get() = channels.keys + ((content as? LayerContent.Group)?.layers?.flatMap { it.allChannels }.orEmpty())
