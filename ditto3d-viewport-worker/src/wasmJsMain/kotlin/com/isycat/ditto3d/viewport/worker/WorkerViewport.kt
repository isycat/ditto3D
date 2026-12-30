@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.viewport.worker

import com.isycat.ditto3d.renderer.Area
import com.isycat.ditto3d.renderer.CanvasRenderer
import com.isycat.ditto3d.renderer.Material
import com.isycat.ditto3d.renderer.MaterialRun
import com.isycat.ditto3d.renderer.MemoryView
import com.isycat.ditto3d.renderer.MeshData
import com.isycat.ditto3d.renderer.MeshDraw
import com.isycat.ditto3d.renderer.OverlayVertices
import com.isycat.ditto3d.renderer.Overlays
import com.isycat.ditto3d.renderer.PixelOrder
import com.isycat.ditto3d.renderer.Renderer
import com.isycat.ditto3d.renderer.updateTexture

/** The meshes that the scene worker sent, with their textures and overlays. */
internal class WorkerViewport(val renderer: Renderer, private val canvas: CanvasRenderer) {
    private class SceneMesh {
        /** The textures of each material. */
        val textures = ArrayList<LongArray>()

        /** Whether each material's emission texture contains any non-black RGB texel. */
        val hasGlow = ArrayList<Boolean>()

        /** The material of each material slot. */
        var uses = intArrayOf(0)

        /** The material slots whose faces don't show from behind. */
        var hiddenBacks = intArrayOf()
        var materials = listOf(Material())
        var plainMaterials = listOf(Material())
        var hasSurface = false
        var visible = true
        var points = OverlayVertices.NONE
        var seams = OverlayVertices.NONE
    }

    private val meshes = LinkedHashMap<Long, SceneMesh>()

    /** Meshes that were hidden before they came. */
    private val hidden = HashSet<Long>()
    private var planes = OverlayVertices.NONE
    private var topLines = OverlayVertices.NONE
    private var litFaces = OverlayVertices.NONE
    private var lastTexture = 0L
    private var lastVersion = 0L

    val meshCount: Int get() = meshes.size

    fun setMesh(id: Long, vertices: JsAny, indices: JsAny, runs: IntArray) {
        val vertexView = MemoryView(vertices)
        val indexView = MemoryView(indices)
        val vertexCount = (vertexView.bytes / MeshData.VERTEX_BYTES).toInt()
        val indexCount = (indexView.bytes / MeshData.INDEX_BYTES).toInt()
        val parts = List(runs.size / RUN_NUMBERS) {
            MaterialRun(runs[it * RUN_NUMBERS], runs[it * RUN_NUMBERS + 1], runs[it * RUN_NUMBERS + 2])
        }
        val data = if (parts.isEmpty()) {
            MeshData(vertexView, vertexCount, indexView, indexCount)
        } else {
            MeshData(vertexView, vertexCount, indexView, indexCount, parts)
        }
        renderer.setMesh(id, data)
        meshes.getOrPut(id) { SceneMesh() }.hasSurface = data.indexCount > 0
    }

    fun moveVertices(id: Long, byteOffset: Int, vertices: JsAny) =
        renderer.replaceVertices(id, byteOffset / MeshData.VERTEX_BYTES, MemoryView(vertices))

    fun setMeshOverlays(id: Long, points: JsAny, seams: JsAny) {
        val mesh = meshes.getOrPut(id) { SceneMesh() }
        mesh.points = overlay(points)
        mesh.seams = overlay(seams)
    }

    fun setPlanes(vertices: JsAny) {
        planes = overlay(vertices)
    }

    fun setLitFaces(vertices: JsAny) {
        litFaces = overlay(vertices)
    }

    fun setTopLines(vertices: JsAny) {
        topLines = overlay(vertices)
    }

    private fun overlay(vertices: JsAny): OverlayVertices {
        val view = MemoryView(vertices)
        return if (view.bytes == 0L) OverlayVertices.NONE else OverlayVertices(view, ++lastVersion)
    }

    fun setMeshVisible(id: Long, visible: Boolean) {
        if (visible) hidden -= id else hidden += id
    }

    fun removeMesh(id: Long) {
        hidden -= id
        val mesh = meshes.remove(id) ?: return
        renderer.removeMesh(id)
        mesh.textures.forEach(::removeTextures)
    }

    private fun removeTextures(textures: LongArray) {
        for (texture in textures) if (texture != 0L) renderer.removeTexture(texture)
    }

    /** Gives every material slot the material that [uses] names, and lets go of those after the last one. */
    fun setMaterials(id: Long, uses: IntArray) {
        val mesh = meshes[id] ?: return
        val count = uses.max() + 1
        while (mesh.textures.size > count) {
            removeTextures(mesh.textures.removeAt(mesh.textures.lastIndex))
            if (mesh.hasGlow.size > mesh.textures.size) mesh.hasGlow.removeAt(mesh.hasGlow.lastIndex)
        }
        mesh.uses = uses
        mesh.showMaterials()
    }

    fun setHiddenBacks(id: Long, slots: IntArray) {
        val mesh = meshes[id] ?: return
        mesh.hiddenBacks = slots
        mesh.showMaterials()
    }

    fun setTexture(id: Long, material: Int, slot: Int, width: Int, height: Int, rgba: JsAny) {
        val mesh = meshes[id] ?: return
        val use = TextureSlot.entries.getOrNull(slot) ?: return
        while (mesh.textures.size <= material) {
            mesh.textures += LongArray(TextureSlot.entries.size)
            mesh.hasGlow += false
        }
        val textures = mesh.textures[material]
        if (textures[slot] == 0L) textures[slot] = ++lastTexture
        renderer.setTexture(textures[slot], width, height, MemoryView(rgba), use.colour, PixelOrder.RGBA)
        if (use == TextureSlot.EMISSION) mesh.hasGlow[material] = hasNonBlackRgb(rgba)
        mesh.showMaterials()
    }

    fun updateTexture(id: Long, material: Int, slot: Int, areas: JsAny, rgba: JsAny) {
        val mesh = meshes[id] ?: return
        val texture = mesh.textures.getOrNull(material)?.getOrNull(slot) ?: return
        val list = List(length(areas) / AREA_NUMBERS) {
            val at = it * AREA_NUMBERS
            Area(int(areas, at), int(areas, at + 1), int(areas, at + 2), int(areas, at + 3))
        }
        renderer.updateTexture(texture, list, MemoryView(rgba))
        if (slot == TextureSlot.EMISSION.ordinal && mesh.hasGlow.getOrNull(material) == false && hasNonBlackRgb(rgba)) {
            mesh.hasGlow[material] = true
            mesh.showMaterials()
        }
    }

    fun removeTexture(id: Long, material: Int, slot: Int) {
        val mesh = meshes[id] ?: return
        val textures = mesh.textures.getOrNull(material) ?: return
        val texture = textures.getOrNull(slot)?.takeIf { it != 0L } ?: return
        renderer.removeTexture(texture)
        textures[slot] = 0L
        if (slot == TextureSlot.EMISSION.ordinal && material < mesh.hasGlow.size) mesh.hasGlow[material] = false
        mesh.showMaterials()
    }

    private fun SceneMesh.showMaterials() {
        val looks = uses.map { index -> textures.getOrNull(index)?.toMaterial(hasGlow.getOrNull(index) == true) ?: Material() }
        // Slots without a material of their own have the first one, so those behind the last that hides its backs need one too.
        val count = maxOf(looks.size, (hiddenBacks.maxOrNull() ?: -1) + 2)
        materials = List(count) { slot -> (looks.getOrNull(slot) ?: looks.first()).copy(hidesBacks = slot in hiddenBacks) }
        plainMaterials = List(count) { slot -> Material(hidesBacks = slot in hiddenBacks) }
    }

    private fun LongArray.toMaterial(glows: Boolean) = Material(
        baseColour = this[TextureSlot.BASE_COLOUR.ordinal],
        surface = this[TextureSlot.SURFACE.ordinal],
        emission = if (glows) this[TextureSlot.EMISSION.ordinal] else 0L,
        normal = this[TextureSlot.NORMAL.ordinal],
        lobes = this[TextureSlot.LOBES.ordinal],
        emissionStrength = true,
    )

    fun draw(frame: ViewportFrame, activeId: Long) {
        val active = meshes[activeId]
        val draws = meshes.mapNotNull { (id, mesh) ->
            if (!mesh.hasSurface) return@mapNotNull null
            val shown = if (frame.activeOnly) id == activeId else id !in hidden
            if (!shown) return@mapNotNull null
            val materials = if (frame.showsPaint) mesh.materials else mesh.plainMaterials
            MeshDraw(id, materials, selected = frame.outlines(id))
        }
        val dotted = active?.takeIf { frame.showsVertices && activeId !in hidden }
        val overlays = Overlays(
            triangles = litFaces,
            planes = planes,
            lines = dotted?.seams ?: OverlayVertices.NONE,
            points = dotted?.points ?: OverlayVertices.NONE,
            topLines = topLines,
        )
        canvas.render(frame.frame, draws, overlays)
    }

    fun close() {
        canvas.close()
        renderer.close()
    }

    private companion object {
        const val AREA_NUMBERS = 4
        const val RUN_NUMBERS = 3
    }
}

/** The order in which `WebViewport` numbers a material's textures. */
private enum class TextureSlot(val colour: Boolean = false) { BASE_COLOUR(colour = true), SURFACE, EMISSION(colour = true), NORMAL, LOBES }

private fun length(array: JsAny): Int = js("array.length")

private fun int(array: JsAny, index: Int): Int = js("array[index]")

private fun hasNonBlackRgb(rgba: JsAny): Boolean = js(
    """((a) => {
    if ((a.byteOffset & 3) === 0 && (a.byteLength & 3) === 0) {
        const w = new Uint32Array(a.buffer, a.byteOffset, a.byteLength >>> 2);
        for (let i = 0; i < w.length; i++) if ((w[i] & 0x00ffffff) !== 0) return true;
        return false;
    }
    for (let i = 0; i + 2 < a.length; i += 4) if ((a[i] | a[i + 1] | a[i + 2]) !== 0) return true;
    return false;
})(rgba)""",
)

internal fun ints(array: JsAny, count: Int) = IntArray(count) { int(array, it) }
