@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core.strokes

import cnames.structs.DmStrokeModel
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.kernel.cinterop.dm_stroke_model_add_picture
import com.isycat.ditto3d.kernel.cinterop.dm_stroke_model_create
import com.isycat.ditto3d.kernel.cinterop.dm_stroke_model_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_stroke_model_paint
import com.isycat.ditto3d.kernel.cinterop.dm_stroke_model_smudge
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import platform.posix.size_tVar

actual fun strokeModelOf(triangles: StrokeTriangles): StrokeModel? {
    if (triangles.slots.isEmpty()) return null
    val model = with(triangles) {
        dm_stroke_model_create(positions.refTo(0), normals.refTo(0), uvs.refTo(0), slots.asUIntArray().refTo(0), slots.size.toUInt())
    }
    return model?.let(::NativeStrokeModel)
}

private class NativeStrokeModel(private val model: CPointer<DmStrokeModel>) : StrokeModel() {
    override fun add(picture: PaintingPixels, srgb: Boolean): Int = with(picture) {
        val place = bytes.usePinned {
            dm_stroke_model_add_picture(
                model,
                width.toUInt(),
                height.toUInt(),
                components.toUInt(),
                depth.ordinal.toUInt(),
                if (srgb) 1u else 0u,
                it.addressOf(0),
            )
        }
        check(place >= 0) { "The picture could not be handed over" }
        place
    }

    override fun paint(runs: ByteArray, slot: Int, width: Int, height: Int): ByteArray = memScoped {
        val length = alloc<size_tVar>()
        val painted = runs.usePinned {
            dm_stroke_model_paint(
                model,
                slot.toUInt(),
                width.toUInt(),
                height.toUInt(),
                it.addressOf(0).reinterpret(),
                runs.size.convert(),
                length.ptr,
            )
        }
        NativeSceneActor.copyAndFreeBytes(painted, length.value.toLong())
    }

    override fun smudge(runs: ByteArray, slot: Int, canvases: SmudgedCanvases) = with(canvases) {
        val parts = this.canvases.flatMap { listOf(it.values, it.coverage) }.filter { it.isNotEmpty() }
        val places = parts.runningFold(0L) { place, part -> place + part.size }
        val changed = nativeHeap.allocArray<FloatVar>(places.last())
        try {
            parts.forEachIndexed { i, part ->
                part.usePinned { memcpy(changed + places[i], it.addressOf(0), (part.size.toLong() * Float.SIZE_BYTES).convert()) }
            }
            val isDone = dm_stroke_model_smudge(
                model,
                slot.toUInt(),
                width.toUInt(),
                height.toUInt(),
                runs.asUByteArray().refTo(0),
                runs.size.convert(),
                sources.asUIntArray().refTo(0),
                clear.asUByteArray().refTo(0),
                UIntArray(this.canvases.size) { this.canvases[it].components.toUInt() }.refTo(0),
                this.canvases.size.toUInt(),
                changed,
            )
            check(isDone == 1) { "The strokes could not be painted" }
            parts.forEachIndexed { i, part ->
                part.usePinned { memcpy(it.addressOf(0), changed + places[i], (part.size.toLong() * Float.SIZE_BYTES).convert()) }
            }
        } finally {
            nativeHeap.free(changed)
        }
    }

    override fun close() = dm_stroke_model_destroy(model)
}
