package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Chip
import com.isycat.compose.ditto.ContextMenu
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.core.CHANNEL_ID_BASE_COLOR
import com.isycat.ditto3d.core.CHANNEL_ID_EMISSIVE
import com.isycat.ditto3d.core.CHANNEL_ID_HEIGHT
import com.isycat.ditto3d.core.CHANNEL_ID_METALLIC
import com.isycat.ditto3d.core.CHANNEL_ID_OPACITY
import com.isycat.ditto3d.core.CHANNEL_ID_ROUGHNESS
import com.isycat.ditto3d.core.ChannelSettings
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrChannelSolo
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.SubstanceChannel
import com.isycat.dittomat.SubstanceMaps
import com.isycat.dittomat.channels
import toolkit.ui.Icons

private const val EMISSIVE_TOGGLE_EPS = 0.001f
private const val DEFAULT_EMISSIVE_G = 0.45f
private const val DEFAULT_EMISSIVE_B = 0.12f
private const val CODE_BASE_COLOR = 0
private const val CODE_METALLIC = 1
private const val CODE_ROUGHNESS = 2
private const val CODE_HEIGHT = 3
private const val CODE_EMISSIVE = 6
private const val CODE_OPACITY = 7

/** [code] is the channel's own number, by which a layer's mask and blends know it. */
internal enum class StandardChannel(val id: String, val code: Int, val solo: PbrChannelSolo, val blends: Boolean = true) {
    BaseColor(CHANNEL_ID_BASE_COLOR, CODE_BASE_COLOR, PbrChannelSolo.BaseColor),
    Roughness(CHANNEL_ID_ROUGHNESS, CODE_ROUGHNESS, PbrChannelSolo.Roughness),
    Metallic(CHANNEL_ID_METALLIC, CODE_METALLIC, PbrChannelSolo.Metallic),
    Height(CHANNEL_ID_HEIGHT, CODE_HEIGHT, PbrChannelSolo.Height),
    Emissive(CHANNEL_ID_EMISSIVE, CODE_EMISSIVE, PbrChannelSolo.Emissive),
    Opacity(CHANNEL_ID_OPACITY, CODE_OPACITY, PbrChannelSolo.Opacity, blends = false),
    ;

    val bit: Int get() = 1 shl code
}

/** The channels that a layer with [material] paints. A `.sbsar` graph leaves those alone that it makes no picture for. Null: all. */
internal fun layerChannels(material: DittoMatData): Int? {
    val graph = material.substance?.let(SubstanceMaps::known) ?: return null
    val without = StandardChannel.entries.fold(MaterialLayerItem(0, "", kind = "Fill").channelMask) { mask, channel ->
        mask and
            channel.bit.inv()
    }
    return graph.channels().keys.mapNotNull { it.standard() }.fold(without) { mask, channel -> mask or channel.bit }
}

private fun SubstanceChannel.standard(): StandardChannel? = when (this) {
    SubstanceChannel.BaseColor, SubstanceChannel.Diffuse -> StandardChannel.BaseColor
    SubstanceChannel.Roughness, SubstanceChannel.Glossiness -> StandardChannel.Roughness
    SubstanceChannel.Metallic, SubstanceChannel.Specular -> StandardChannel.Metallic
    SubstanceChannel.Height -> StandardChannel.Height
    SubstanceChannel.Emissive -> StandardChannel.Emissive
    SubstanceChannel.Opacity -> StandardChannel.Opacity
    SubstanceChannel.Occlusion, SubstanceChannel.Normal -> null
}

internal fun StandardChannel.label(): String = when (this) {
    StandardChannel.BaseColor -> Ditto3dStrings.channelBaseColor()
    StandardChannel.Roughness -> Ditto3dStrings.channelRoughness()
    StandardChannel.Metallic -> Ditto3dStrings.channelMetallic()
    StandardChannel.Height -> Ditto3dStrings.channelHeight()
    StandardChannel.Emissive -> Ditto3dStrings.channelEmissive()
    StandardChannel.Opacity -> Ditto3dStrings.paintOpacity()
}

@Composable
private fun StandardChannel.color(): Color = when (this) {
    StandardChannel.BaseColor -> Ditto.colors.primary
    StandardChannel.Roughness -> Ditto.colors.axisY
    StandardChannel.Metallic -> Ditto.colors.axisZ
    StandardChannel.Height -> Ditto.colors.warning
    StandardChannel.Emissive -> Ditto.colors.axisX
    StandardChannel.Opacity -> Ditto.colors.onSurfaceVariant
}

private fun PaintBrushState.paints(channel: StandardChannel): Boolean = when (channel) {
    StandardChannel.BaseColor -> paintBaseColor
    StandardChannel.Roughness -> paintRoughness
    StandardChannel.Metallic -> paintMetallic
    StandardChannel.Height -> paintHeight
    StandardChannel.Emissive -> paintEmissive
    StandardChannel.Opacity -> paintOpacity
}

private fun PaintBrushState.toggled(channel: StandardChannel): PaintBrushState = when (channel) {
    StandardChannel.BaseColor -> copy(paintBaseColor = !paintBaseColor)
    StandardChannel.Roughness -> copy(paintRoughness = !paintRoughness)
    StandardChannel.Metallic -> copy(paintMetallic = !paintMetallic)
    StandardChannel.Height -> copy(paintHeight = !paintHeight)
    StandardChannel.Emissive -> withToggledEmissive()
    StandardChannel.Opacity -> copy(paintOpacity = !paintOpacity)
}

private fun PaintBrushState.withToggledEmissive(): PaintBrushState {
    val isDark = emissiveStrength <= EMISSIVE_TOGGLE_EPS && emissiveR + emissiveG + emissiveB <= EMISSIVE_TOGGLE_EPS
    return if (paintEmissive || !isDark) {
        copy(paintEmissive = !paintEmissive)
    } else {
        copy(paintEmissive = true, emissiveR = 1f, emissiveG = DEFAULT_EMISSIVE_G, emissiveB = DEFAULT_EMISSIVE_B, emissiveStrength = 1f)
    }
}

/** The channels that a layer filter changes. A press hands [onToggle] the bit of one. */
@Composable
internal fun FilterChannels(channels: Int, onToggle: (bit: Int) -> Unit) = ChannelChips {
    for (channel in StandardChannel.entries.filter { it.blends }) {
        Chip(channel.label(), channels and channel.bit != 0, { onToggle(channel.bit) }, channel.color())
    }
}

/** The channels that the brush paints. */
@Composable
internal fun BrushChannels(doc: Ditto3dDocument, brush: PaintBrushState) {
    RowsCaption(Ditto3dStrings.paintChannels())
    ChannelChips {
        for (channel in StandardChannel.entries) {
            ContextMenu({ channelMenu(doc, channel) }) {
                Chip(channel.label(), brush.paints(channel), { doc.paint.updateBrush { it.toggled(channel) } }, channel.color())
            }
        }
        for (channel in doc.state.projectSettings.customChannels()) {
            ContextMenu({ customChannelMenu(doc, channel) }) {
                Chip(
                    channel.name,
                    doc.paint.customBrushEnabled[channel.name] == true,
                    { on ->
                        doc.paint.customBrushEnabled[channel.name] = on
                        if (on && channel.name !in doc.paint.customBrushValues) doc.paint.customBrushValues[channel.name] = 1f
                    },
                    Ditto.colors.tertiary,
                )
            }
        }
    }
}

/** The channels that a layer adds to, and the project's own ones. */
@Composable
internal fun LayerChannels(doc: Ditto3dDocument, layer: MaterialLayerItem) {
    RowsCaption(Ditto3dStrings.paintLayerChannels()) {
        IconButton(DittoIcons.Settings, Ditto3dStrings.paintChannelSettings(), { doc.openChannelSettings() }, size = IconSize.Small)
    }
    ChannelChips {
        for (channel in StandardChannel.entries) {
            ContextMenu({ channelMenu(doc, channel, layer.id) }) {
                Chip(
                    channel.label(),
                    layer.channelMask and channel.bit != 0,
                    { doc.paint.toggleLayerChannel(layer.id, channel.bit) },
                    channel.color(),
                )
            }
        }
        for (channel in doc.state.projectSettings.customChannels()) {
            val delete = { doc.pendingDeleteChannel = channel.name }
            ContextMenu({ customChannelMenu(doc, channel, delete) }) {
                Chip(channel.name, true, { doc.openChannelSettings(channel.id) }, Ditto.colors.tertiary, onRemove = delete)
            }
        }
        IconButton(DittoIcons.Add, Ditto3dStrings.paintChannelAdd(), { doc.addChannelDialogOpen = true })
    }
}

/** The name of a channel of the project: its own in the language in use, or the one the user gave it. */
internal fun channelName(channel: ChannelSettings): String = channel.standard()?.label() ?: channel.name

@Composable
internal fun channelColor(channel: ChannelSettings): Color = channel.standard()?.color() ?: Ditto.colors.tertiary

private fun ChannelSettings.standard(): StandardChannel? = StandardChannel.entries.firstOrNull { it.id == id }

/** Names the rows under it, with small [actions] of theirs at its end. */
@Composable
internal fun RowsCaption(text: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = Ditto.sizes.control), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), Ditto.type.caption, Ditto.colors.onSurfaceVariant)
        actions()
    }
}

@Composable
private fun ChannelChips(chips: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(CHIP_GAP), Arrangement.spacedBy(CHIP_GAP)) { chips() }

private val CHIP_GAP = 4.dp

private fun channelMenu(doc: Ditto3dDocument, channel: StandardChannel, layerId: Int? = null): List<MenuEntry> = buildList {
    add(MenuItem(Ditto3dStrings.paintChannelSettings()) { doc.openChannelSettings(channel.id) })
    if (layerId != null && channel.blends) {
        add(MenuItem(Ditto3dStrings.paintChannelBlend(), submenu = { channelBlendMenu(doc, layerId, channel.code) }))
    }
    val isSoloed = doc.customChannelSolo == null && doc.channelSolo == channel.solo
    add(
        MenuItem(Ditto3dStrings.paintSolo(), checked = isSoloed) {
            doc.view.setChannelSolo(if (isSoloed) PbrChannelSolo.Lit else channel.solo)
        },
    )
}

private fun customChannelMenu(doc: Ditto3dDocument, channel: ChannelSettings, onDelete: (() -> Unit)? = null): List<MenuEntry> = buildList {
    val isSoloed = doc.customChannelSolo == channel.name
    add(MenuItem(Ditto3dStrings.paintChannelSettings()) { doc.openChannelSettings(channel.id) })
    add(MenuItem(Ditto3dStrings.paintSolo(), checked = isSoloed) { doc.view.setCustomChannelSolo(channel.name.takeUnless { isSoloed }) })
    if (onDelete != null) {
        add(MenuLine)
        add(MenuItem(Ditto3dStrings.paintDeleteChannel(), Icons.Trash, deletes = true, onClick = onDelete))
    }
}

private val CHANNEL_BLEND_MODES = listOf(
    PaintBlendMode.Normal,
    PaintBlendMode.Multiply,
    PaintBlendMode.Add,
    PaintBlendMode.Screen,
    PaintBlendMode.Overlay,
    PaintBlendMode.SoftLight,
    PaintBlendMode.HardLight,
    PaintBlendMode.Darken,
    PaintBlendMode.Lighten,
    PaintBlendMode.NormalCombine,
)

private fun channelBlendMenu(doc: Ditto3dDocument, layerId: Int, channelCode: Int): List<MenuEntry> = CHANNEL_BLEND_MODES.map { mode ->
    MenuItem(mode.label) { doc.paint.setChannelBlendOverride(layerId, channelCode, enabled = true, blendMode = mode) }
} + MenuLine + MenuItem(Ditto3dStrings.paintChannelBlendClear()) {
    doc.paint.setChannelBlendOverride(layerId, channelCode, enabled = false)
}
