package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.withAddedObjects
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.Texture2D
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sign

/** The endings of the pictures that ditto3D reads. */
val IMAGE_EXTENSIONS: List<String> = listOf("png", "jpg", "jpeg", "webp", "tga", "bmp")

val IMAGE_PATTERNS: List<String> = IMAGE_EXTENSIONS.map { "*.$it" }

/** The longer side of an image in a scene without meshes, as large as a new cube. */
private const val IMAGE_SIZE = 2f

/** The room beside images, as a share of their size. */
private const val IMAGE_GAP = 0.05f

/** From this pitch on, an image lies flat for a view from above or below. */
private const val LYING_PITCH = 1.3f
private const val QUARTER_TURN = (PI / 2).toFloat()

/** The largest texture that every graphics card shows. */
private const val LARGEST_IMAGE = 8192

internal fun SceneEditorDocument.pickImage() {
    context.scope.launch { Ditto3dHostHooks.onPickPictureFile?.invoke()?.let { addImages(listOf(it)) } }
}

/** Adds each of [files] as a flat mesh that shows the picture. What can't be read is told, and the rest is added. */
internal fun SceneEditorDocument.addImages(files: List<FilePath>) {
    context.scope.launch {
        announceRunning(Ditto3dStrings.statusImportingFile(files.joinToString { it.name }))
        val running = announcement
        val unread = ArrayList<String>()
        val images = files.mapNotNull { file -> readImage(file).also { if (it == null) unread += file.name } }
        if (announcement === running) announcement = null
        if (images.isNotEmpty()) {
            val label = images.singleOrNull()?.let { Ditto3dStrings.objectAdd(it.first) } ?: Ditto3dStrings.imagesAdd(images.size)
            history.run(label, EditScope()) { placeImages(images, label) }
        }
        if (unread.isNotEmpty()) notice(Ditto3dStrings.imageUnreadable(unread.joinToString()))
    }
}

/** The picture in [file] and its name, or null when it can't be read. */
private suspend fun SceneEditorDocument.readImage(file: FilePath): Pair<String, Texture2D>? = try {
    decodePicture(PictureFile(file.name, readSceneFileBytes(context, file)))?.let { file.nameWithoutExtension to it.shownEverywhere() }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

/** Itself, or a smaller copy where it is larger than graphics cards can show. The project then keeps the copy. */
private suspend fun Texture2D.shownEverywhere(): Texture2D {
    val longer = max(width, height)
    if (longer <= LARGEST_IMAGE) return this
    val small = withContext(Dispatchers.Default) {
        scaledDown((width.toLong() * LARGEST_IMAGE / longer).toInt(), (height.toLong() * LARGEST_IMAGE / longer).toInt())
    }
    val name = "${file?.name.orEmpty().substringBeforeLast('.')}.png"
    return Texture2D(small.width, small.height, small.pixels, file = encodePng(small)?.let { PictureFile(name, it) })
}

private suspend fun SceneEditorDocument.placeImages(images: List<Pair<String, Texture2D>>, label: String) {
    val bounds = state.objectsById.values.filter { it.isMesh && it.visible }.map { it.bounds }
    val sheets = imageSheets(images.map { (_, picture) -> picture.width.toFloat() / picture.height }, bounds, camera)
    val added = images.zip(sheets) { (name, picture), sheet ->
        val id = sceneFiles.readSceneFile("obj", sheet.toObj(picture.width, picture.height).encodeToByteArray()).meshes.single().id
        texturesByMesh = texturesByMesh + (id to listOf(PbrTextureSet(baseColor = picture)))
        primitives.objectInfo(id, name)
    }
    showImages(added, label, around = bounds)
}

/** Selects the images in Edit and shows them with what they stand beside. Elsewhere, work goes on with the mesh and the view as they are. */
private fun SceneEditorDocument.showImages(images: List<SceneObjectInfo>, label: String, around: List<BoundingBox>) {
    val editing = state.macroMode == MacroMode.Model && state.toolMode == ModelToolMode.MeshEdit
    if (editing || state.activeObject() == null) {
        addObjects(images, label)
        unionImportedBounds(images.map { it.bounds } + around)?.let { camera = camera.frameBounds(it) }
    } else {
        state = state.withAddedObjects(images)
        announce(label)
    }
    requestRender()
}

/** A flat rectangle around [center]. [right] and [up] are half its sides. */
internal class ImageSheet(val center: Vec3, val right: Vec3, val up: Vec3) {
    /**
     * One face with a picture of [width] by [height] pixels on it. It ends in the middle of the outermost pixels: textures repeat, so
     * beyond that they would mix with those of the opposite edge.
     */
    fun toObj(width: Int, height: Int): String = buildString {
        val u = HALF / width
        val v = HALF / height
        val corners = listOf(center - right - up, center + right - up, center + right + up, center - right + up)
        for (corner in corners) appendLine("v ${corner.x} ${corner.y} ${corner.z}")
        append("vt $u $v\nvt ${1f - u} $v\nvt ${1f - u} ${1f - v}\nvt $u ${1f - v}\nf 1/1 2/2 3/3 4/4\n")
    }
}

/**
 * Where images of these [aspects] (width by height) go: upright side by side, turned to the side of the scene that [camera] sees,
 * and lying for a view from above or below. They start to the right of the meshes with these [bounds], where none hides them, on the
 * same ground and as large as the largest of them.
 */
internal fun imageSheets(aspects: List<Float>, bounds: List<BoundingBox>, camera: OrbitCamera): List<ImageSheet> {
    val lying = abs(camera.pitchRad) > LYING_PITCH
    val square = camera.copy(
        yawRad = round(camera.yawRad / QUARTER_TURN) * QUARTER_TURN,
        pitchRad = if (lying) sign(camera.pitchRad) * QUARTER_TURN else 0f,
    )
    val right = square.right().wholeNumbers()
    val up = square.up().wholeNumbers()
    val forward = square.forward().wholeNumbers()
    val size = bounds.maxOfOrNull { maxOf(it.size.x, it.size.y, it.size.z) }?.takeIf { it > 0f } ?: IMAGE_SIZE
    val gap = size * IMAGE_GAP
    val around = unionImportedBounds(bounds)
    val middle = around?.center ?: Vec3.ZERO
    val ground = around?.min?.y ?: 0f
    val depth = if (lying) ground * forward.y else middle.dot(forward)
    val sides = aspects.map { aspect -> if (aspect >= 1f) size to size / aspect else size * aspect to size }
    val row = sides.sumOf { it.first.toDouble() }.toFloat() + gap * (sides.size - 1)
    var left = around?.let { middle.dot(right) + abs((it.size * HALF).dot(right)) + gap } ?: (-row * HALF)
    return sides.map { (width, height) ->
        val upward = if (lying) middle.dot(up) else ground + height * HALF
        val center = right * (left + width * HALF) + up * upward + forward * depth
        left += width + gap
        ImageSheet(center, right * (width * HALF), up * (height * HALF))
    }
}

private const val HALF = 0.5f

private fun Vec3.wholeNumbers() = Vec3(round(x), round(y), round(z))

private const val BYTE_MASK = 0xFF
private val CHANNEL_SHIFTS = intArrayOf(24, 16, 8, 0)

/** Each pixel is the average of those that it stands for. */
internal fun Texture2D.scaledDown(toWidth: Int, toHeight: Int): Texture2D {
    val w = toWidth.coerceIn(1, width)
    val h = toHeight.coerceIn(1, height)
    val from = pixels
    val out = IntArray(w * h) { at ->
        val rows = spanOf(at / w, h, height)
        val columns = spanOf(at % w, w, width)
        var pixel = 0
        for (shift in CHANNEL_SHIFTS) {
            var sum = 0
            for (row in rows) for (column in columns) sum += (from[row * width + column] ushr shift) and BYTE_MASK
            pixel = pixel or ((sum / (rows.count() * columns.count())) shl shift)
        }
        pixel
    }
    return Texture2D(w, h, out)
}

/** Which of [all] pixels the one [at] a place among [fewer] stands for. */
private fun spanOf(at: Int, fewer: Int, all: Int): IntRange = (at.toLong() * all / fewer).toInt() until ((at + 1L) * all / fewer).toInt()
