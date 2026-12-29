package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.LabelColumn
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.core.ChannelColorSpace
import com.isycat.ditto3d.core.ChannelDataFormat
import com.isycat.ditto3d.core.ChannelSettings
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.NormalMapFormat
import com.isycat.ditto3d.core.NormalMixingMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Icons

private val UDIM_TILES = listOf(1, 2, 3, 4)
private const val MAX_SEAM_BLEND_PX = 8.0

private val PAGE_WIDTH = 640.dp
private val SETTING_NAMES = 214.dp

internal fun generalSettings(doc: Ditto3dDocument): SettingsPage {
    val settings = doc.state.projectSettings
    val units = listOf(Choice<LengthUnit?>(null, Ditto3dStrings.projectUnitsDefault())) +
        LengthUnit.METRIC_OPTIONS.map { Choice<LengthUnit?>(it, it.suffix) }
    return SettingsPage(
        key = ProjectSettingsDocument.GENERAL,
        name = Ditto3dStrings.projectGeneral(),
        icon = DittoIcons.Tune,
        sections = listOf(
            SettingsSection(
                Ditto3dStrings.projectUnits(),
                listOf(
                    choice(
                        Ditto3dStrings.projectDocumentUnits(),
                        Ditto3dStrings.projectDocumentUnitsAbout(),
                        units,
                        settings.lengthUnitOverride,
                    ) { unit ->
                        doc.updateProjectSettings { it.copy(lengthUnitOverride = unit) }
                    },
                ),
            ),
            normalSettings(doc),
            textureSettings(doc),
        ),
    )
}

private fun normalSettings(doc: Ditto3dDocument): SettingsSection {
    val settings = doc.state.projectSettings
    val mixes = listOf(
        Choice(NormalMixingMode.Combine, Ditto3dStrings.projectNormalCombine()),
        Choice(NormalMixingMode.Replace, Ditto3dStrings.projectNormalReplace()),
    )
    return SettingsSection(
        Ditto3dStrings.projectNormals(),
        listOf(
            choice(
                Ditto3dStrings.projectNormalFormat(),
                Ditto3dStrings.projectNormalFormatAbout(),
                NormalMapFormat.entries.map { Choice(it, it.label) },
                settings.normalMapFormat,
            ) { format -> doc.updateProjectSettings { it.copy(normalMapFormat = format) } },
            choice(Ditto3dStrings.projectNormalMixing(), Ditto3dStrings.projectNormalMixingAbout(), mixes, settings.normalMixing) { mode ->
                doc.updateProjectSettings { it.copy(normalMixing = mode) }
            },
        ),
    )
}

private fun textureSettings(doc: Ditto3dDocument): SettingsSection {
    val brush = doc.state.paintBrush
    return SettingsSection(
        Ditto3dStrings.projectTextures(),
        listOf(
            pick(
                Ditto3dStrings.projectTextureSize(),
                Ditto3dStrings.projectTextureSizeAbout(),
                paintSizes.map { Option(it, "$it\u00D7$it px") },
                brush.textureResolution,
            ) { doc.paint.reprojectActiveResolution(it) },
            pick(
                Ditto3dStrings.projectUdim(),
                Ditto3dStrings.projectUdimAbout(),
                UDIM_TILES.map { Option(it, if (it == 1) Ditto3dStrings.projectUdimOne() else Ditto3dStrings.projectUdimSome(it)) },
                doc.state.uvPrefs.udimTiles,
            ) { tiles ->
                doc.updateUvPrefs { it.copy(udimTiles = tiles) }
                doc.changedOutsideHistory()
            },
            amount(
                Ditto3dStrings.projectSeamBlend(),
                Ditto3dStrings.projectSeamBlendAbout(),
                brush.seamBlendPx.toFloat(),
                Limits(0.0..MAX_SEAM_BLEND_PX, Shown.Pixels),
            ) {
                doc.paint.setSeamBlendPx(it.toInt())
                doc.changedOutsideHistory()
            },
        ),
    )
}

private fun channelSettings(channel: ChannelSettings, onUpdate: (ChannelSettings) -> Unit): List<Setting> = listOf(
    pick(
        Ditto3dStrings.projectChannelFormat(),
        Ditto3dStrings.projectChannelFormatAbout(),
        ChannelDataFormat.entries.map { Option(it, it.label) },
        channel.format,
    ) { format ->
        val space = if (format == ChannelDataFormat.Srgb8) ChannelColorSpace.Srgb else ChannelColorSpace.Linear
        onUpdate(channel.copy(format = format, colorSpace = space))
    },
    choice(
        Ditto3dStrings.projectChannelSpace(),
        Ditto3dStrings.projectChannelSpaceAbout(),
        listOf(
            Choice(ChannelColorSpace.Srgb, ChannelColorSpace.Srgb.label),
            Choice(ChannelColorSpace.Linear, Ditto3dStrings.projectSpaceLinear()),
        ),
        channel.colorSpace,
    ) { onUpdate(channel.copy(colorSpace = it)) },
    amount(
        Ditto3dStrings.projectChannelDefault(),
        Ditto3dStrings.projectChannelDefaultAbout(),
        channel.defaultValue,
        Limits(0.0..1.0, Shown.Percent),
    ) {
        onUpdate(channel.copy(defaultValue = it))
    },
)

/** The channels of [doc], each with a heading of its own. It scrolls to the one that is [sought], then calls [onFound]. */
internal class ChannelsPage(
    private val doc: Ditto3dDocument,
    private val sought: String?,
    private val onFound: () -> Unit,
    private val onAdd: () -> Unit,
    private val onDelete: (name: String) -> Unit,
) {
    /** The list beside the page would name each section, so there are only some while a search has to find them ([searched]). */
    fun page(searched: Boolean): SettingsPage = SettingsPage(
        key = ProjectSettingsDocument.CHANNELS,
        name = Ditto3dStrings.projectChannels(),
        icon = Icons.Layers,
        sections = if (searched) {
            doc.state.projectSettings.channels.map {
                SettingsSection(channelName(it), settingsOf(it))
            }
        } else {
            emptyList()
        },
        content = { Content(it) },
    )

    private fun settingsOf(channel: ChannelSettings) = channelSettings(channel) { next ->
        doc.updateProjectSettings { it.withUpdatedChannel(channel.id) { next } }
    }

    @Composable
    private fun Content(modifier: Modifier) = ScrollColumn(modifier) {
        Column(Modifier.padding(horizontal = 28.dp, vertical = 20.dp).widthIn(max = PAGE_WIDTH), Arrangement.spacedBy(22.dp)) {
            doc.state.projectSettings.channels.forEachIndexed { at, channel ->
                key(channel.id) { ChannelSection(channel, first = at == 0) }
            }
        }
    }

    @Composable
    private fun ChannelSection(channel: ChannelSettings, first: Boolean) {
        val place = remember { BringIntoViewRequester() }
        if (sought == channel.id) {
            LaunchedEffect(channel.id) {
                // The page has to be laid out first.
                withFrameNanos { }
                place.bringIntoView()
                onFound()
            }
        }
        Column(Modifier.fillMaxWidth().bringIntoViewRequester(place)) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp).heightIn(min = 32.dp),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(channelColor(channel), RoundedCornerShape(3.dp)))
                Text(channelName(channel), Modifier.weight(1f).semantics { heading() }, Ditto.type.headline, Ditto.colors.onSurface)
                if (!channel.builtIn) IconButton(DittoIcons.Delete, Ditto3dStrings.paintChannelDelete(), { onDelete(channel.name) })
                if (first) Button(Ditto3dStrings.paintChannelAdd(), onAdd, icon = DittoIcons.Add)
            }
            PropertyRows(column = remember { LabelColumn(SETTING_NAMES) }) {
                settingsOf(channel).forEach { PropertyRow(it.name, tip = it.about, onPage = true, value = it.value) }
            }
        }
    }
}
