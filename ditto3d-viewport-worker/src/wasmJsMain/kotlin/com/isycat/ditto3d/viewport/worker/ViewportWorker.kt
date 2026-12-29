@file:OptIn(ExperimentalWasmJsInterop::class, kotlin.js.ExperimentalJsExport::class)

package com.isycat.ditto3d.viewport.worker

import com.isycat.ditto3d.renderer.CanvasRenderer
import com.isycat.ditto3d.renderer.GridSpots
import com.isycat.ditto3d.renderer.Renderer
import com.isycat.ditto3d.renderer.finish
import com.isycat.ditto3d.renderer.open
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.promise
import kotlin.js.Promise

/** What `viewport-worker.mjs` calls. It draws one viewport. */
private var open: WorkerViewport? = null

private var gridSpots: GridSpots? = null

private val viewport: WorkerViewport get() = checkNotNull(open) { "The viewport is not open" }

/** Answers with the name of the GPU, or null if the browser has no WebGPU. */
@OptIn(DelicateCoroutinesApi::class)
@JsExport
fun openViewport(canvas: JsAny): Promise<JsAny?> = GlobalScope.promise {
    // The browser's viewport draws one sample a pixel, which keeps large scenes smooth on small GPUs.
    val renderer = Renderer.open(smooth = false) ?: return@promise null
    open = WorkerViewport(renderer, CanvasRenderer(renderer, canvas))
    renderer.name.toJsString()
}

/**
 * All arrays are `Uint8Array`s, but for [runs]: an `Int32Array` with the material slot, first index and number of indices of each
 * part of the mesh. Points and seams are shown on the active mesh.
 */
@JsExport
fun setMesh(id: Long, vertices: JsAny, indices: JsAny, runs: JsAny, count: Int) = viewport.setMesh(id, vertices, indices, ints(runs, count))

@JsExport
fun moveVertices(id: Long, byteOffset: Int, vertices: JsAny) = viewport.moveVertices(id, byteOffset, vertices)

@JsExport
fun setMeshOverlays(id: Long, points: JsAny, seams: JsAny) = viewport.setMeshOverlays(id, points, seams)

@JsExport
fun setMeshVisible(id: Long, visible: Boolean) = viewport.setMeshVisible(id, visible)

@JsExport
fun removeMesh(id: Long) = viewport.removeMesh(id)

@JsExport
fun setTexture(id: Long, material: Int, slot: Int, width: Int, height: Int, rgba: JsAny) =
    viewport.setTexture(id, material, slot, width, height, rgba)

/** [areas] is an `Int32Array` of x, y, width and height, and [rgba] holds only their texels, one area after the other. */
@JsExport
fun updateTexture(id: Long, material: Int, slot: Int, areas: JsAny, rgba: JsAny) = viewport.updateTexture(id, material, slot, areas, rgba)

@JsExport
fun removeTexture(id: Long, material: Int, slot: Int) = viewport.removeTexture(id, material, slot)

/** [uses] is an `Int32Array` with the material that each material slot has, or -1 for none. */
@JsExport
fun setMaterials(id: Long, uses: JsAny, count: Int) = viewport.setMaterials(id, ints(uses, count))

/** [slots] is an `Int32Array` with the material slots whose faces don't show from behind. */
@JsExport
fun setHiddenBacks(id: Long, slots: JsAny, count: Int) = viewport.setHiddenBacks(id, ints(slots, count))

@JsExport
fun setSymmetryPlanes(vertices: JsAny) = viewport.setPlanes(vertices)

/** Triangles over the surfaces of the meshes, which hide those behind them. */
@JsExport
fun setLitFaces(vertices: JsAny) = viewport.setLitFaces(vertices)

/** Lines over everything. */
@JsExport
fun setTopLines(vertices: JsAny) = viewport.setTopLines(vertices)

/** [circles] is a `Float32Array` with x, z and radius of each circle the grid shows in. Empty is a grid all around the camera. */
@JsExport
fun setGridSpots(circles: JsAny, count: Int) {
    gridSpots = if (count == 0) null else GridSpots(floats(circles, 0, count))
}

/** [camera] and [grid] are the `Float32Array`s that [readFrame] explains. */
@JsExport
fun drawViewport(options: JsAny, camera: JsAny, grid: JsAny, active: Long) =
    viewport.draw(readFrame(options, camera, grid, gridSpots), active)

@JsExport
fun meshCount(): Int = viewport.meshCount

@OptIn(DelicateCoroutinesApi::class)
@JsExport
fun finishDrawing(): Promise<JsAny?> = GlobalScope.promise {
    viewport.renderer.finish()
    null
}

@JsExport
fun closeViewport() {
    open?.close()
    open = null
}

/** Nothing to do until the worker calls. */
fun main() = Unit
