@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.NativePixelTarget
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.interpretCPointer
import kotlinx.coroutines.channels.Channel
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/**
 * The bitmaps that the pictures of the model are copied into, and the one that the window shows, together with the camera and
 * the place of the handles it was drawn with.
 *
 * The kernel's thread fills them. The window's thread takes the newest between two of its frames, so all that one frame of the
 * window draws goes with the same picture.
 */
internal class ShownPictures {
    private class Slot(val bitmap: Bitmap, val target: NativePixelTarget) {
        val image: ImageBitmap = bitmap.asComposeImageBitmap()
    }

    private class Started(val frame: Long, val camera: OrbitCamera, val handles: Vec3?)

    private class Picture(val slot: Slot, val camera: OrbitCamera?, val handles: Vec3?)

    /** Held while the shown bitmap is drawn, which copies its pixels, and while bitmaps change hands or are closed. */
    private val lock = SynchronizedObject()
    private var slots: List<Slot> = emptyList()
    private var waiting: Picture? = null
    private var shown: Picture? = null

    /** Of [shown], so that the window draws anew when it changes. */
    private var image: ImageBitmap? by mutableStateOf(null)

    /** The frames on their way, oldest first. Only for the kernel's thread. */
    private val onTheirWay = ArrayDeque<Started>()
    private val arrivals = Channel<Unit>(Channel.CONFLATED)

    var width: Int = 0
        private set
    var height: Int = 0
        private set
    val isEmpty: Boolean get() = slots.isEmpty()

    /** The picture that arrived last. The window may not show it yet. */
    val newest: ImageBitmap? get() = waiting?.slot?.image

    var camera: OrbitCamera? by mutableStateOf(null)
        private set
    var handles: Vec3? by mutableStateOf(null)
        private set

    /** The one for the next picture, which is neither in the window nor about to be. It stays the same until it is filled. */
    private var filling: Slot? = null

    /** The pixels for the next picture. Only for the kernel's thread, like all that fills them. */
    val free: NativePixelTarget get() = slotToFill().target

    private fun slotToFill(): Slot = filling ?: synchronized(lock) {
        slots.first { it !== waiting?.slot && it !== shown?.slot }
    }.also { filling = it }

    fun resize(width: Int, height: Int) {
        if (this.width == width && this.height == height && slots.isNotEmpty()) return
        val next = List(SLOTS) { slot(width, height) }
        synchronized(lock) {
            // The window keeps the one it shows until there is a new one.
            for (slot in slots) if (slot !== shown?.slot) slot.bitmap.close()
            waiting = null
            slots = next
        }
        filling = null
        this.width = width
        this.height = height
    }

    private fun slot(width: Int, height: Int): Slot {
        val bitmap = Bitmap()
        bitmap.allocPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE))
        val pixels = bitmap.peekPixels() ?: error("No pixels for a picture of $width x $height")
        check(pixels.rowBytes == width * BYTES_PER_PIXEL) { "The rows of a picture of $width x $height have gaps" }
        val address = interpretCPointer<COpaque>(pixels.addr) ?: error("No address for a picture of $width x $height")
        pixels.close()
        return Slot(bitmap, NativePixelTarget(address, width * height * BYTES_PER_PIXEL))
    }

    /** Remembers what the frame with the number [frame] is drawn with until it arrives. */
    fun started(frame: Long, camera: OrbitCamera, handles: Vec3?) {
        onTheirWay += Started(frame, camera, handles)
    }

    /** The frame [frame] is now in [free]. Those started before it never come any more. */
    fun delivered(frame: Long): ImageBitmap {
        var arrived: Started? = null
        while (onTheirWay.firstOrNull()?.let { it.frame <= frame } == true) arrived = onTheirWay.removeFirst()
        val slot = slotToFill()
        slot.bitmap.notifyPixelsChanged()
        synchronized(lock) { waiting = Picture(slot, arrived?.camera, arrived?.handles) }
        filling = null
        arrivals.trySend(Unit)
        return slot.image
    }

    /** Forgets the frames on their way, because the graphics card starts anew. */
    fun forgetStarted() = onTheirWay.clear()

    /** Shows each picture that arrives with the window's next frame, for as long as the view is there. */
    suspend fun showEach() {
        while (true) {
            // Runs before anything of a frame is composed, laid out or drawn.
            withFrameNanos { showNewest() }
            arrivals.receive()
        }
    }

    private fun showNewest() = synchronized(lock) {
        val next = waiting
        val before = shown
        if (next == null || next === before) return@synchronized
        shown = next
        image = next.slot.image
        camera = next.camera
        handles = next.handles
        if (before != null && before.slot !in slots) before.slot.bitmap.close()
    }

    /** Hands the bitmap in the window to [draw], or null if there is none. */
    fun withShown(draw: (ImageBitmap?) -> Unit) = synchronized(lock) { draw(image.takeIf { shown != null }) }

    fun close() {
        synchronized(lock) {
            val all = slots + listOfNotNull(shown?.slot?.takeIf { it !in slots })
            slots = emptyList()
            waiting = null
            shown = null
            for (slot in all) slot.bitmap.close()
        }
        filling = null
        width = 0
        height = 0
    }

    private companion object {
        /** One in the window, one that waits for it, and one to fill. */
        const val SLOTS = 3
        const val BYTES_PER_PIXEL = 4
    }
}
