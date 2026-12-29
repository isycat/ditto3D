@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.viewport.worker

import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Camera
import com.isycat.ditto3d.renderer.Channel
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.Glow
import com.isycat.ditto3d.renderer.Grid
import com.isycat.ditto3d.renderer.GridSpots
import com.isycat.ditto3d.renderer.Shading

internal class ViewportFrame(
    val frame: Frame,
    /** Whether only the active mesh is shown, even if it is hidden. */
    val activeOnly: Boolean,
    /** Whether meshes show their textures. */
    val showsPaint: Boolean,
    val showsVertices: Boolean,
    /** Whether a line goes round the mesh with this id. */
    val outlines: (Long) -> Boolean,
)

/** What a frame of `viewport.mjs` says besides its numbers. */
private external interface FrameOptions : JsAny {
    val width: Int
    val height: Int
    val shading: Int
    val solo: Int
    val displacementScale: Float
    val orthographic: Boolean
    val singleMesh: Boolean
    val showPaint: Boolean
    val showGrid: Boolean
    val dots: Boolean
    val background: JsAny

    /** Red, green and blue, the middle and the reach. */
    val glow: JsAny?

    /** Red, green and blue of the line around the chosen meshes. */
    val outline: JsAny

    /** The ids of those meshes. */
    val outlined: JsAny
}

/**
 * Reads the numbers that `WebViewport.updateCamera` writes. [camera] is the view projection. [grid] has rows of four:
 * position, view forward, right, up, half size and distance, step and reach, the view projection and three colours.
 */
internal fun readFrame(options: JsAny, camera: JsAny, grid: JsAny, spots: GridSpots?): ViewportFrame {
    val from = options.unsafeCast<FrameOptions>()
    val background = floats(from.background, 0, 4)
    val forward = floats(grid, FORWARD, 3)
    val position = floats(grid, 0, 3)
    val right = floats(grid, RIGHT, 3)
    val up = floats(grid, UP, 3)
    val frame = Frame(
        width = from.width,
        height = from.height,
        camera = Camera(
            viewProjection = floats(camera, 0, 16),
            position = position,
            viewDirection = floatArrayOf(-forward[0], -forward[1], -forward[2]),
            right = right,
            up = up,
            distance = float(grid, DISTANCE),
            orthographic = from.orthographic,
        ),
        background = Background(background, background, from.glow?.let(::readGlow)),
        grid = Grid(
            step = float(grid, STEP),
            fadeRadius = float(grid, REACH),
            halfSize = floats(grid, HALF_SIZE, 2),
            centre = floatArrayOf(position[0], position[2]),
            lines = floats(grid, LINES, 4),
            axisX = floats(grid, AXIS_X, 4),
            axisZ = floats(grid, AXIS_Z, 4),
            spots = spots,
        ).takeIf { from.showGrid && !from.singleMesh },
        outline = colour(from.outline, 0),
        // The browser does not draw edges yet, so without its surface a mesh would be gone.
        shading = Shading.entries[from.shading].takeIf { it != Shading.WIREFRAME } ?: Shading.STUDIO,
        // The first one is the lit surface.
        channel = Channel.entries.getOrNull(from.solo - 1),
        bloom = true,
        displacement = from.displacementScale,
    )
    return ViewportFrame(frame, from.singleMesh, from.showPaint, from.dots) { includes(from.outlined, it) }
}

private fun readGlow(values: JsAny) = Glow(colour(values, 0), floats(values, 3, 2), float(values, 5))

private const val FORWARD = 4
private const val RIGHT = 8
private const val UP = 12
private const val HALF_SIZE = 16
private const val DISTANCE = 19
private const val STEP = 20
private const val REACH = 21
private const val LINES = 40
private const val AXIS_X = 44
private const val AXIS_Z = 48

private fun colour(array: JsAny, start: Int) = floats(array, start, 3) + 1f

internal fun floats(array: JsAny, start: Int, count: Int) = FloatArray(count) { float(array, start + it) }

private fun float(array: JsAny, index: Int): Float = js("array[index]")

private fun includes(ids: JsAny, id: Long): Boolean = js("ids.includes(id)")
