package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.brushes.TIP_SIZE
import com.isycat.ditto3d.core.brushes.builtInTip
import com.isycat.ditto3d.core.substance.SubstanceSource
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import kotlin.math.PI

private const val DEG_TO_RAD = (PI / 180.0).toFloat()

internal fun ScenePaintLayers.applyPaintAlpha(preset: PaintAlphaPreset, angleDeg: Float = doc.state.paintBrush.angleDeg) {
    doc.paint.updateBrush { it.copy(alphaPreset = preset, customAlphaName = null, angleDeg = angleDeg) }
    customAlpha = null
    showBrushAlpha()
}

/** Gives the brush of the active mesh its alpha. A mesh that can't have layers yet gets it with its first ones. */
private fun ScenePaintLayers.showBrushAlpha() {
    val set = doc.activePaintSet ?: return
    doc.context.scope.launch { if (hasLayers(set) || createLayers(set)) sendBrushAlpha(set) }
}

internal suspend fun ScenePaintLayers.sendBrushAlpha(set: PaintSet) {
    withContext(Dispatchers.Default) { builtInTip(doc.state.paintBrush.alphaPreset) }
    val tip = brushTip()
    setAlpha(set, tip?.width ?: 0, tip?.height ?: 0, tip?.pixels, doc.state.paintBrush.angleRad)
}

/** The angle of the brush's tip as the kernel takes it. */
internal val PaintBrushState.angleRad: Float get() = angleDeg * DEG_TO_RAD

/** The tip of the brush as the kernel takes it, or null for a plain round dab. */
internal class BrushTip(val width: Int, val height: Int, val pixels: FloatArray)

internal fun ScenePaintLayers.brushTip(): BrushTip? = customAlpha?.run { BrushTip(width, height, pixels) }
    ?: builtInTip(doc.state.paintBrush.alphaPreset)?.let { BrushTip(TIP_SIZE, TIP_SIZE, it) }

internal data class DecodedBrushAlpha(
    val width: Int,
    val height: Int,
    val pixels: FloatArray,
    val fileName: String,
    val rgba: ByteArray? = null,
    /** The graph that the tip was made with, and its settings. */
    val substance: SubstanceSource? = null,
)

internal expect suspend fun readBrushAlpha(doc: Ditto3dDocument, file: FilePath): DecodedBrushAlpha?

/** Asks for a picture or a `.sbsar` file and makes a tip of it. [unreadable] says which picture could not be read. */
internal suspend fun Ditto3dDocument.pickTip(unreadable: (String) -> String): DecodedBrushAlpha? {
    val chosen = Ditto3dHostHooks.onPickImageFile?.invoke() ?: return null
    if (chosen.isSubstance) return substanceTip(chosen)
    return readBrushAlpha(this, chosen) ?: null.also { noticeFailure(unreadable(chosen.name)) }
}

internal fun ScenePaintLayers.pickAndLoadPaintAlpha() = doc.context.scope.launch {
    val decoded = doc.pickTip { Ditto3dStrings.paintDecodeFailed(it) } ?: return@launch
    loadedAlphas.removeAll { it.fileName.equals(decoded.fileName, ignoreCase = true) }
    loadedAlphas.add(decoded)
    selectLoadedPaintAlpha(decoded)
    doc.announce(Ditto3dStrings.paintAlphaLoaded(name = decoded.fileName, width = decoded.width, height = decoded.height))
}

internal fun ScenePaintLayers.selectLoadedPaintAlpha(decoded: DecodedBrushAlpha) {
    customAlpha = decoded
    doc.paint.updateBrush { it.copy(alphaPreset = PaintAlphaPreset.None, customAlphaName = decoded.fileName) }
    showBrushAlpha()
}

internal fun ScenePaintLayers.turnPaintAlpha(angleDeg: Float) {
    doc.paint.updateBrush { it.copy(angleDeg = angleDeg) }
    showBrushAlpha()
}

internal fun brushAlphaPixels(argbPixels: IntArray): FloatArray = FloatArray(argbPixels.size) { i ->
    val argb = argbPixels[i]
    val red = ((argb ushr SHIFT_R) and BYTE_MASK) * INV_255
    val green = ((argb ushr SHIFT_G) and BYTE_MASK) * INV_255
    val blue = (argb and BYTE_MASK) * INV_255
    val alpha = (argb ushr SHIFT_A) * INV_255
    ((LUM_R * red + LUM_G * green + LUM_B * blue) * alpha).coerceIn(0f, 1f)
}

private const val BYTE_MASK = 0xFF
private const val INV_255 = 1f / 255f
private const val LUM_R = 0.299f
private const val LUM_G = 0.587f
private const val LUM_B = 0.114f
private const val SHIFT_R = 16
private const val SHIFT_G = 8
private const val SHIFT_A = 24
