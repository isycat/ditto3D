package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ChannelColorSpace
import com.isycat.ditto3d.core.ChannelDataFormat
import com.isycat.ditto3d.core.ChannelSettings

/** How the kernel keeps a custom channel, in its own codes. Exports write the texture of the channel in this format. */
internal data class ChannelStorage(
    val default: Float = 0f,
    val depth: Int = DEPTH_UNKNOWN,
    val space: Int = SPACE_LINEAR,
    val unclamped: Boolean = false,
)

/** The storage of every custom channel by its name. A channel from an old project can be without settings. */
internal fun ScenePaintLayers.channelStorages(): Map<String, ChannelStorage> {
    val hasProjectCustom = doc.state.projectSettings.channels.any { !it.builtIn }
    if (customChannels.isEmpty() && !hasProjectCustom) return emptyMap()
    return buildMap {
        for (name in customChannels) put(name, ChannelStorage())
        if (hasProjectCustom) {
            for (ch in doc.state.projectSettings.channels) {
                if (!ch.builtIn) put(ch.name, ch.storage())
            }
        }
    }
}

internal fun ScenePaintLayers.storageOf(channel: String): ChannelStorage = channelStorages()[channel] ?: ChannelStorage()

private fun ChannelSettings.storage(): ChannelStorage {
    val depth = when (format) {
        ChannelDataFormat.Srgb8 -> DEPTH_8_SRGB
        ChannelDataFormat.L8, ChannelDataFormat.Rgb8, ChannelDataFormat.Rgba8 -> DEPTH_8
        ChannelDataFormat.L16, ChannelDataFormat.Rgb16 -> DEPTH_16
        ChannelDataFormat.L16F, ChannelDataFormat.Rgb16F, ChannelDataFormat.Rgba16F -> DEPTH_16_FLOAT
        ChannelDataFormat.L32F, ChannelDataFormat.Rgb32F -> DEPTH_32_FLOAT
    }
    val space = when {
        !format.isColor -> SPACE_NONE
        colorSpace == ChannelColorSpace.Srgb -> SPACE_SRGB
        else -> SPACE_LINEAR
    }
    return ChannelStorage(defaultValue, depth, space, unclamped = depth >= DEPTH_16_FLOAT)
}

private const val DEPTH_UNKNOWN = 0
private const val DEPTH_8_SRGB = 0
private const val DEPTH_8 = 1
private const val DEPTH_16 = 2
private const val DEPTH_16_FLOAT = 3
private const val DEPTH_32_FLOAT = 4
private const val SPACE_LINEAR = 0
private const val SPACE_SRGB = 1
private const val SPACE_NONE = 4
