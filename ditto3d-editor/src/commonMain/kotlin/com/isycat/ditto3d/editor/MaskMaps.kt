package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReferenceField
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectBytes
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import kotlinx.coroutines.launch
import toolkit.ui.Icons

private const val TILING = 2
private const val OFFSET_U = 3
private const val OFFSET_V = 4
private const val ROTATION = 5
private const val HARDNESS = 6
private const val EDGE_BLEND = 7
private const val MAX_EDGE_BLEND = 0.45
private const val FULL_TURN_RAD = 2 * kotlin.math.PI

/** A picture from a file is made smaller than this before a mask takes it. */
private const val MAX_PICTURE_EDGE = 4096

private val SWATCH_GREY = Color(0xFF808080)

/** Its settings, with those of how a picture or material is laid over the surface. */
internal fun MaskEffect.settings(): List<EffectSetting> = if (!showsMaps) {
    kind.settings()
} else {
    buildList {
        addAll(kind.settings())
        val projections = FillProjectionKind.entries.map { it.label() }
        add(EffectSetting.Choice(MaskEffect.PROJECTION, Ditto3dStrings.paintProjection(), projections))
        val tilings = MIN_TILING.toFloat()..MAX_TILING.toFloat()
        add(EffectSetting.Amount(TILING, Ditto3dStrings.paintTiling(), tilings, decimals = 2, logScale = true))
        add(EffectSetting.Share(OFFSET_U, "${Ditto3dStrings.paintOffset()} U", -1.0..1.0))
        add(EffectSetting.Share(OFFSET_V, "${Ditto3dStrings.paintOffset()} V", -1.0..1.0))
        add(EffectSetting.Angle(ROTATION, Ditto3dStrings.paintUvRotation(), FULL_TURN_RAD))
        if (param(MaskEffect.PROJECTION).toInt() == FillProjectionKind.Triplanar.code) {
            add(EffectSetting.Amount(HARDNESS, Ditto3dStrings.paintTriplanarBlend(), 0.5f..16f))
        }
        add(EffectSetting.Share(EDGE_BLEND, Ditto3dStrings.paintEdgeBlend(), 0.0..MAX_EDGE_BLEND))
    }
}

/** This effect with its maps laid over the UVs once and straight. */
internal fun MaskEffect.unplaced(): MaskEffect = listOf(TILING to 1f, OFFSET_U to 0f, OFFSET_V to 0f, ROTATION to 0f, EDGE_BLEND to 0f)
    .fold(this) { effect, (param, value) -> effect.withParam(param, value) }

internal val MaskEffect.materialLink: MaterialLink? get() = materialId?.let { MaterialLink(it, name = "") }

/** What the list calls an effect: what it does, with the picture, material or anchor that it reads. */
internal fun ScenePaintLayers.maskEffectName(effect: MaskEffect): String {
    val read = when (effect.kind) {
        MaskEffectKind.Material -> effect.materialLink?.let(materials::find)?.name.orEmpty()
        else -> effect.anchor
    }
    return if (read.isEmpty()) effect.kind.label else "${effect.kind.label}: $read"
}

/** The effects with the ids that their materials have in this scene. They are new to the layer that they are put on. */
internal fun List<MaskEffect>.relinked(ids: Map<String, String>): List<MaskEffect> = map { effect ->
    effect.copy(anchor = effect.materialId?.let(ids::get) ?: effect.anchor, source = MaskEffect.NEW)
}

/** Which picture or material a mask effect reads. A press picks another one. */
@Composable
internal fun MaskSourceRow(doc: Ditto3dDocument, layerId: Int, index: Int, effect: MaskEffect) {
    if (effect.kind == MaskEffectKind.Material) {
        MaterialRow(doc, effect.materialLink, SWATCH_GREY, canBePlain = false) { chosen ->
            if (chosen != null) doc.paint.setMaskMaterial(layerId, index, chosen)
        }
        val shown = effect.materialLink?.let(doc.paint.materials::find)?.substance
        val set = doc.activePaintSet
        if (shown != null && set != null) SubstanceRows(doc, SubstancePlace.Mask(set, layerId, index), shown)
        return
    }
    val name = Ditto3dStrings.maskPicture()
    PropertyRow(name) {
        ReferenceField(
            value = effect.anchor,
            onOpen = { doc.paint.pickMaskPicture(layerId, index) },
            name = name,
            picture = { Icon(Icons.File, null) },
            modifier = Modifier.weight(1f),
        )
    }
}

/** The entries that add a picture or a material to a mask. */
internal fun maskSourceItems(doc: Ditto3dDocument, layerId: Int, onAdded: () -> Unit): List<MenuEntry> = listOf(
    MenuItem(Ditto3dStrings.maskPictureLoad()) { doc.paint.pickMaskPicture(layerId, onLoaded = onAdded) },
    MenuItem(Ditto3dStrings.paintMaterial(), submenu = {
        doc.paint.materials.withLibrary().map { material ->
            MenuItem(material.name, picture = { MaterialSwatch(material, SWATCH_GREY, Modifier.size(Ditto.sizes.smallIcon)) }) {
                doc.paint.addMaskEffect(layerId, MaskEffectKind.Material.newEffect().copy(anchor = material.id))
                onAdded()
            }
        }
    }),
)

private fun ScenePaintLayers.setMaskMaterial(layerId: Int, index: Int, material: DittoMatData) =
    changeMaskEffect(layerId, index) { it.copy(anchor = material.id) }

/** Asks for a picture and adds it to a mask, or puts it in place of the one at [index]. */
internal fun ScenePaintLayers.pickMaskPicture(layerId: Int, index: Int? = null, onLoaded: () -> Unit = {}) = doc.context.scope.launch {
    val chosen = Ditto3dHostHooks.onPickImageFile?.invoke() ?: return@launch
    if (chosen.isSubstance) {
        if (addSubstanceMask(layerId, index, chosen)) onLoaded()
        return@launch
    }
    val picture = runCatching { decodePicture(PictureFile(chosen.name, readSceneFileBytes(doc.context, chosen))) }.getOrNull()
    if (picture == null) {
        doc.noticeFailure(Ditto3dStrings.paintDecodeFailed(chosen.name))
        return@launch
    }
    setMaskPicture(layerId, index, chosen.name, picture)
    onLoaded()
}

/** Adds a picture to a mask, or puts it in place of the one at [index]. */
internal fun ScenePaintLayers.setMaskPicture(layerId: Int, index: Int?, fileName: String, picture: Texture2D) {
    val pixels = importedFillMaps(PbrTextureSet(baseColor = picture.within(MAX_PICTURE_EDGE))) ?: return
    val name = fileName.within(MaskEffectBytes.ANCHOR_CAPACITY)
    val pictures = mapOf(name to pixels)
    if (index == null) {
        addMaskEffect(layerId, MaskEffectKind.Picture.newEffect().copy(anchor = name), pictures)
    } else {
        val effects = maskEffects(layerId).toMutableList()
        val current = effects.getOrNull(index)?.takeIf { it.kind == MaskEffectKind.Picture } ?: return
        effects[index] = current.copy(anchor = name, source = MaskEffect.NEW)
        setMaskEffects(layerId, effects, Ditto3dStrings.maskChange(current.kind.label), pictures = pictures)
    }
}

/** The start of this text that fits [bytes] of UTF-8. */
private fun String.within(bytes: Int): String {
    var text = this
    while (text.encodeToByteArray().size > bytes) text = text.dropLast(if (text.last().isLowSurrogate()) 2 else 1)
    return text
}

/** This picture halved until it is no larger than [edge]. */
internal fun Texture2D.within(edge: Int): Texture2D {
    var picture = this
    while (maxOf(picture.width, picture.height) > edge) picture = picture.halved()
    return picture
}

private fun Texture2D.halved(): Texture2D {
    val src = pixels
    val srcW = width
    val w = (srcW / 2).coerceAtLeast(1)
    val h = (height / 2).coerceAtLeast(1)
    val maxX = srcW - 1
    val maxY = height - 1
    val out = IntArray(w * h)
    var dst = 0
    for (dy in 0 until h) {
        val y = dy shl 1
        val row0 = y * srcW
        val row1 = (if (y < maxY) y + 1 else maxY) * srcW
        for (dx in 0 until w) {
            val x = dx shl 1
            val right = if (x < maxX) x + 1 else maxX
            out[dst++] = average4(src[row0 + x], src[row0 + right], src[row1 + x], src[row1 + right])
        }
    }
    return Texture2D(w, h, out)
}

private fun average4(c0: Int, c1: Int, c2: Int, c3: Int): Int {
    val b = ((c0 and CHANNEL_MAX) + (c1 and CHANNEL_MAX) + (c2 and CHANNEL_MAX) + (c3 and CHANNEL_MAX) + 2) ushr 2
    val g = (
        ((c0 ushr SHIFT_G) and CHANNEL_MAX) + ((c1 ushr SHIFT_G) and CHANNEL_MAX) +
            ((c2 ushr SHIFT_G) and CHANNEL_MAX) + ((c3 ushr SHIFT_G) and CHANNEL_MAX) + 2
        ) ushr 2
    val r = (
        ((c0 ushr SHIFT_R) and CHANNEL_MAX) + ((c1 ushr SHIFT_R) and CHANNEL_MAX) +
            ((c2 ushr SHIFT_R) and CHANNEL_MAX) + ((c3 ushr SHIFT_R) and CHANNEL_MAX) + 2
        ) ushr 2
    val a = (
        ((c0 ushr SHIFT_A) and CHANNEL_MAX) + ((c1 ushr SHIFT_A) and CHANNEL_MAX) +
            ((c2 ushr SHIFT_A) and CHANNEL_MAX) + ((c3 ushr SHIFT_A) and CHANNEL_MAX) + 2
        ) ushr 2
    return (a shl SHIFT_A) or (r shl SHIFT_R) or (g shl SHIFT_G) or b
}

private const val CHANNEL_MAX = 0xFF
private const val SHIFT_G = 8
private const val SHIFT_R = 16
private const val SHIFT_A = 24

/**
 * Gives the pictures and materials that this edit has put into a mask their texels, where the kernel has none for them.
 * [edge] says how large those are that it has, 0 for none.
 */
internal inline fun LayerEdit.MaskEffects.giveMissingMaps(
    edge: (effect: Int) -> Int,
    setMaterial: (effect: Int, link: MaterialLink) -> Unit,
    setPicture: (effect: Int, pixels: FillMapPixels) -> Unit,
) = effects.forEachIndexed { index, effect ->
    if (!effect.showsMaps || edge(index) > 0) return@forEachIndexed
    effect.materialLink?.let { setMaterial(index, it) }
    if (effect.kind == MaskEffectKind.Picture) pictures[effect.anchor]?.let { setPicture(index, it) }
}
