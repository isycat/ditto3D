package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateMapOf
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.substance.SubstanceDescription
import com.isycat.ditto3d.core.substance.SubstanceException
import com.isycat.ditto3d.core.substance.SubstanceException.Reason
import com.isycat.ditto3d.core.substance.SubstanceFile
import com.isycat.ditto3d.core.substance.SubstanceGraph
import com.isycat.ditto3d.core.substance.SubstancePicture
import com.isycat.ditto3d.core.substance.SubstanceSource
import com.isycat.ditto3d.core.substance.Substances
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.SubstanceChannel
import com.isycat.dittomat.SubstanceMaps
import com.isycat.dittomat.outputsWithoutPlace
import com.isycat.dittomat.substanceMaterial
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import kotlin.math.roundToInt

internal const val SBSAR_EXTENSION = "sbsar"

internal val FilePath.isSubstance: Boolean get() = extension.equals(SBSAR_EXTENSION, ignoreCase = true)

/** 2 to the power of this is the edge of a tip. */
private const val TIP_EDGE = 9

/** Quicker work than this isn't mentioned. */
private const val UNMENTIONED_MS = 600L

/** Reads a `.sbsar` file and renders it small. Says why and returns null if that fails. */
private suspend fun Ditto3dDocument.openSubstance(file: FilePath): SubstanceSource? = trySubstance(file.name) {
    val source = SubstanceSource(SubstanceFile(file.name, readSceneFileBytes(context, file)))
    check(SubstanceMaps.describe(source.file).graphs.isNotEmpty()) { "The file has no graphs" }
    source
}

/** Does something that needs a graph. After a moment it says that it is still at it, and at the end why it failed. */
internal suspend fun <T : Any> Ditto3dDocument.trySubstance(name: String, work: suspend (onStep: (Int, Int) -> Unit) -> T): T? =
    coroutineScope {
        val saying = SubstanceProgress(this@trySubstance, name)
        val waiting = launch { saying.start() }
        try {
            work(saying::step)
        } catch (failed: SubstanceException) {
            saying.failure = failed.reason
            null
        } catch (_: IllegalStateException) {
            saying.failure = Reason.Unreadable
            null
        } finally {
            waiting.cancel()
            saying.finish()
        }
    }

private class SubstanceProgress(private val doc: Ditto3dDocument, private val name: String) {
    var failure: Reason? = null
    private var share = 0f
    private var isSaying = false

    suspend fun start() {
        delay(UNMENTIONED_MS)
        isSaying = true
        while (true) {
            doc.announceRunning(Ditto3dStrings.substanceRendering(name), share)
            delay(UNMENTIONED_MS)
        }
    }

    fun step(done: Int, all: Int) {
        share = done.toFloat() / all.coerceAtLeast(1)
    }

    fun finish() {
        if (isSaying && doc.announcement?.kind == Announcement.Kind.Running) doc.announcement = null
        when (failure) {
            Reason.NoReader -> doc.noticeFailure(Ditto3dStrings.substanceNoReader(name))
            Reason.Unreadable -> doc.noticeFailure(Ditto3dStrings.substanceUnreadable(name))
            Reason.Render -> doc.noticeFailure(Ditto3dStrings.substanceNotRendered(name))
            null -> Unit
        }
    }
}

private fun SubstanceDescription.nameOf(source: SubstanceSource): String =
    graphs[source.graph].label.ifBlank { source.file.name.substringBeforeLast('.') }

/** The graph of a `.sbsar` file as a material. A filter gets what [toFilter] gives for its picture. */
private suspend fun Ditto3dDocument.materialOf(file: FilePath, toFilter: suspend () -> Texture2D? = { null }): DittoMatData? {
    val opened = openSubstance(file) ?: return null
    return trySubstance(file.name) { onStep ->
        val description = SubstanceMaps.describe(opened.file)
        val setting = description.graphs[opened.graph].filtered
        val picture = setting?.let { toFilter() }?.forSubstance(Ditto3dStrings.substancePaintedColor(), gray = false)
        val source = if (setting == null || picture == null) opened else opened.with(setting, picture)
        SubstanceMaps.render(source, ScenePaintLayers.MAT_MAP_SIZE, onStep)
        substanceMaterial(description.nameOf(source), source, ScenePaintLayers.MAT_MAP_SIZE)
    }
}

/**
 * Adds the first graph of a `.sbsar` file to the library, and as a fill layer. A filter changes the base color as it is painted
 * now, and its layer covers that.
 */
internal suspend fun ScenePaintLayers.addSubstanceMaterial(file: FilePath) {
    val set = doc.activePaintSet
    val material = doc.materialOf(file) { set?.let { readStack(it).second.baseColor } } ?: return
    DittoMatRegistry.register(material)
    addMaterialLayer(material)
    val left = material.substance?.let(SubstanceMaps::known)?.outputsWithoutPlace().orEmpty()
    if (left.isNotEmpty()) doc.notice(Ditto3dStrings.substanceOutputsLeft(name = file.name, outputs = left.joinToString { it.label }))
}

/** A picture for a setting is kept in the project as it is, so it is made no larger than this. */
private const val MAX_INPUT_EDGE = 1024
private const val RGBA = 4
private const val ALPHA = 3
private const val BYTE_MAX = 255

/** Where red, green, blue and alpha are in a pixel. */
private val RGBA_SHIFTS = intArrayOf(16, 8, 0, 24)

internal fun Texture2D.forSubstance(name: String, gray: Boolean): SubstancePicture = with(within(MAX_INPUT_EDGE)) {
    if (gray) {
        val shares = brushAlphaPixels(pixels)
        SubstancePicture(name, width, height, 1, ByteArray(shares.size) { shares[it].toByteShare().toByte() })
    } else {
        SubstancePicture(name, width, height, RGBA, argbToRgbaBytes(pixels))
    }
}

private fun Float.toByteShare(): Int = (coerceIn(0f, 1f) * BYTE_MAX).roundToInt()

/** Adds a pattern from a `.sbsar` file to a mask, or puts it in place of the effect at [index]. */
internal suspend fun ScenePaintLayers.addSubstanceMask(layerId: Int, index: Int?, file: FilePath): Boolean {
    val material = doc.materialOf(file) ?: return false
    materials.put(material)
    if (index == null) {
        addMaskEffect(layerId, MaskEffectKind.Material.newEffect().copy(anchor = material.id))
    } else {
        changeMaskEffect(layerId, index) { it.copy(kind = MaskEffectKind.Material, anchor = material.id) }
    }
    return true
}

/** The tip that a `.sbsar` file makes. */
internal suspend fun Ditto3dDocument.substanceTip(file: FilePath): DecodedBrushAlpha? {
    val source = openSubstance(file) ?: return null
    return trySubstance(file.name) { onStep -> tipOf(source, onStep) }
}

internal suspend fun tipOf(source: SubstanceSource, onStep: (Int, Int) -> Unit): DecodedBrushAlpha {
    val output = SubstanceMaps.describe(source.file).graphs[source.graph].tipOutput()
    val picture = Substances.render(source, TIP_EDGE, listOfNotNull(output), onStep).first()
    val w = picture.width
    val h = picture.height
    val colors = IntArray(w * h)
    val opaque = BYTE_MAX shl RGBA_SHIFTS[ALPHA]
    if (picture.hasColor) {
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val r = picture.value(x, y, 0).toByteShare() shl RGBA_SHIFTS[0]
                val g = picture.value(x, y, 1).toByteShare() shl RGBA_SHIFTS[1]
                val b = picture.value(x, y, 2).toByteShare() shl RGBA_SHIFTS[2]
                val a = picture.value(x, y, ALPHA).toByteShare() shl RGBA_SHIFTS[ALPHA]
                colors[row + x] = r or g or b or a
            }
        }
    } else {
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val v = picture.value(x, y, 0).toByteShare()
                colors[row + x] = opaque or (v shl RGBA_SHIFTS[0]) or (v shl RGBA_SHIFTS[1]) or v
            }
        }
    }
    return DecodedBrushAlpha(w, h, brushAlphaPixels(colors), source.file.name, substance = source)
}

/** The output that most looks like a tip: a cutout, a height, any other gray one, or the first. */
private fun SubstanceGraph.tipOutput(): String? {
    val best = listOf(SubstanceChannel.Opacity, SubstanceChannel.Height).firstNotNullOfOrNull { wanted ->
        outputs.firstOrNull { SubstanceChannel.of(it) == wanted }
    }
    return (best ?: outputs.firstOrNull { it.channels == 1 } ?: outputs.firstOrNull())?.id
}

/** What shows a graph with settings of its own. */
internal sealed interface SubstancePlace {
    data class Fill(val set: PaintSet, val layerId: Int) : SubstancePlace

    data class Mask(val set: PaintSet, val layerId: Int, val index: Int) : SubstancePlace

    data object Brush : SubstancePlace

    data class Tip(val name: String) : SubstancePlace
}

/** Renders graphs again as their settings change. The last change wins, and one that is under way for the same place stops. */
internal class SubstanceEdits(private val paint: ScenePaintLayers) {
    private val doc get() = paint.doc
    private val running = HashMap<SubstancePlace, Job>()

    /** What the controls show while the pictures for it are still being made. */
    private val wanted = mutableStateMapOf<SubstancePlace, SubstanceSource>()

    fun shown(place: SubstancePlace, settled: SubstanceSource): SubstanceSource = wanted[place] ?: settled

    fun change(place: SubstancePlace, source: SubstanceSource) {
        wanted[place] = source
        running.remove(place)?.cancel()
        running[place] = doc.context.scope.launch {
            try {
                delay(SETTLE_MS)
                doc.trySubstance(source.file.name) { onStep ->
                    if (place is SubstancePlace.Tip) showTip(tipOf(source, onStep)) else show(place, source, onStep)
                }
            } finally {
                if (wanted[place] === source) wanted.remove(place)
            }
        }
    }

    private fun showTip(tip: DecodedBrushAlpha) {
        val at = paint.loadedAlphas.indexOfFirst { it.fileName == tip.fileName }
        if (at < 0) return
        paint.loadedAlphas[at] = tip
        if (doc.state.paintBrush.customAlphaName == tip.fileName) paint.selectLoadedPaintAlpha(tip)
    }

    /** Another material with the new settings takes the place of the one there, so that undoing brings that one back. */
    private suspend fun show(place: SubstancePlace, source: SubstanceSource, onStep: (Int, Int) -> Unit) {
        val old = paint.materialAt(place) ?: return
        val name = if (old.substance?.graph == source.graph) old.name else SubstanceMaps.describe(source.file).nameOf(source)
        SubstanceMaps.render(source, ScenePaintLayers.MAT_MAP_SIZE, onStep)
        val next = substanceMaterial(name, source, ScenePaintLayers.MAT_MAP_SIZE)
        if (paint.materialAt(place)?.id != old.id) return
        paint.materials.replace(old, next)
        when (place) {
            is SubstancePlace.Fill -> {
                val fill = paint.fillConfigs[place.set to place.layerId] ?: return
                val edit = LayerEdit.ConfigureFill(place.layerId, fillConfigFromPreset(next, fill), changeMaps = true)
                val scope = EditScope(painted = listOf(place.set), merge = place)
                doc.history.edit(Ditto3dStrings.substanceChange(), scope) { paint.runEdit(place.set, edit) }.join()
            }
            is SubstancePlace.Mask -> {
                paint.changeMaskEffect(place.layerId, place.index, drag = place) { it.copy(anchor = next.id) }
                paint.finishSettingDrag()
            }
            SubstancePlace.Brush -> doc.paint.updateBrush { it.copy(materialPresetName = next.name, materialId = next.id) }
            is SubstancePlace.Tip -> Unit
        }
    }

    private companion object {
        /** A slider passes many values on its way. */
        const val SETTLE_MS = 120L
    }
}

private fun ScenePaintLayers.materialAt(place: SubstancePlace): DittoMatData? = when (place) {
    is SubstancePlace.Fill -> fillConfigs[place.set to place.layerId]?.materialLink
    is SubstancePlace.Mask -> maskEffects(place.layerId).getOrNull(place.index)?.materialLink?.takeIf { doc.activePaintSet == place.set }
    SubstancePlace.Brush -> doc.state.paintBrush.materialLink
    is SubstancePlace.Tip -> null
}?.let(materials::find)
