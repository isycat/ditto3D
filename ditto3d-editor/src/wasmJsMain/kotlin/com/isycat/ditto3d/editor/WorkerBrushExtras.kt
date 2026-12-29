package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.toJsBytes

/** What the scene worker knows of the brush apart from its settings: the picture of the stencil and the custom channels, per mesh. */
internal class WorkerBrushExtras(private val paint: Ditto3dPaintController) {
    private val stencils = HashMap<PaintSet, DecodedBrushAlpha>()
    private val customChannels = HashMap<PaintSet, List<CustomBrushChannel>>()

    /** Sends what the worker does not have yet for a stroke with [brush]. */
    suspend fun send(set: PaintSet, brush: PaintBrushState) = when (brush.tool) {
        PaintToolKind.Stencil -> sendStencil(set)
        PaintToolKind.Brush, PaintToolKind.Eraser -> sendCustomChannels(set, paint.customBrushChannels(brush.channelMask))
        else -> Unit
    }

    private suspend fun sendStencil(set: PaintSet) {
        val stencil = paint.customAlpha?.takeIf { it.rgba != null }
        if (stencils[set] === stencil) return
        val pixels = stencil?.rgba?.let { rgba -> JsArray<JsAny?>().also { it[0] = rgba.toJsBytes() } }
        paint.doc.actor.paintCommandRaw(set, "stencilImage", listOf(stencil?.width ?: 0, stencil?.height ?: 0), pixels)
        if (stencil == null) stencils -= set else stencils[set] = stencil
    }

    private suspend fun sendCustomChannels(set: PaintSet, channels: List<CustomBrushChannel>) {
        if (customChannels[set].orEmpty() == channels) return
        val names = JsArray<JsAny?>()
        channels.forEachIndexed { index, channel -> names[index] = channel.name.encodeToByteArray().toJsBytes() }
        val numbers = channels.flatMap { (_, value, storage) ->
            listOf(value, storage.default, storage.depth, storage.space, if (storage.unclamped) 1 else 0)
        }
        paint.doc.actor.paintCommandRaw(set, "customBrush", numbers, names)
        customChannels[set] = channels
    }

    /** The worker has a new paint stack for this mesh, which knows nothing yet. */
    fun forget(set: PaintSet) {
        stencils -= set
        customChannels -= set
    }

    fun clear() {
        stencils.clear()
        customChannels.clear()
    }
}

/** Tells the worker of a custom channel and how it is stored. */
internal suspend fun Ditto3dPaintController.registerChannel(set: PaintSet, name: String) {
    val storage = storageOf(name)
    val numbers = List(COLOURS) { storage.default } + listOf(1, storage.depth, storage.space, if (storage.unclamped) 1 else 0)
    doc.actor.paintCommandRaw(set, "channel", numbers, textArgument(name))
}

private const val COLOURS = 3
