package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.substance.SubstanceSource
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.SubstanceMaps
import com.isycat.dittomat.meshMapKinds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Edge of a fill's square material maps, and the edge that would match the detail of the texture they cover. */
internal data class FillMapDetail(val edge: Int, val wanted: Int)

/** What shows a material: a fill layer, or the effect at [maskEffect] in the mask of a layer. */
internal data class FillMapPlace(val set: PaintSet, val layerId: Int, val maskEffect: Int? = null)

/** Evaluated material maps, ready to be given to a fill or mask. Returns its mesh's textures, or null when that is gone. */
internal typealias PreparedFillMaps = suspend (FillMapPlace) -> PbrTextureSet?

/** Maps to evaluate. [set] is the one whose baked maps the material reads, or null when it looks the same everywhere. */
internal data class FillMapTarget(val material: DittoMatData, val edge: Int, val set: PaintSet?) {
    /** Baked maps are smooth, and four floats a texel. */
    val bakedEdge: Int get() = edge.coerceAtMost(MAX_BAKED_EDGE)

    /** Whether maps for this are right for [now]. Those of a `.sbsar` graph are shown in between, before finer ones. */
    fun suits(now: FillMapTarget): Boolean = if (material.substance == null) this == now else material == now.material

    private companion object {
        const val MAX_BAKED_EDGE = 1024
    }
}

/** What a platform provides for [FillDetail]. */
internal interface FillMapSource {
    /** Largest edge of a fill's material maps on this platform. */
    val maxFillMapEdge: Int

    /** Null where there are no maps, or while the mesh has no paint layers yet. */
    suspend fun fillMapDetail(place: FillMapPlace): FillMapDetail?

    /** Evaluates a material away from the kernel, so that painting goes on meanwhile. */
    suspend fun prepareFillMaps(target: FillMapTarget): PreparedFillMaps
}

/**
 * Material edits show at once with small maps. This then replaces the maps of linked fills and masks with ones as detailed as
 * the painted texture. It evaluates in the background and leaves the small maps up until the result is there.
 */
internal class FillDetail(private val layers: ScenePaintLayers) {
    private var job: Job? = null
    private var stale = false

    /** Call after anything that can change the material of a fill or mask, its tiling or the texture size. */
    fun refresh() {
        stale = true
        if (job?.isActive == true) return
        job = layers.doc.context.scope.launch {
            while (stale) {
                stale = false
                delay(SETTLE_MS)
                if (!stale) sharpenAll()
            }
        }
    }

    /** Waits until every fill and mask has its full detail, for exports. */
    suspend fun finish() {
        job?.join()
    }

    private suspend fun sharpenAll() {
        for ((target, places) in linked().entries.groupBy({ (place, link) -> targetOf(place, link) }) { it.key }) {
            if (target != null) sharpen(places, target)
        }
    }

    private suspend fun sharpen(places: List<FillMapPlace>, target: FillMapTarget) {
        val prepared = runCatching { prepare(places, target) }
        prepared.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        // Without memory for more detail, the maps stay as they are.
        val apply = prepared.getOrNull() ?: return
        for (place in places) {
            while (layers.strokeOpen) delay(SETTLE_MS)
            // The layer may have changed meanwhile. Whatever changed it also asked for another pass.
            layers.doc.history.unrecorded {
                if (isWanted(place, target)) apply(place)?.let { layers.attachTexture(place.set, it) }
            }
        }
        if (target.material.substance != null) stale = true
    }

    private suspend fun isWanted(place: FillMapPlace, target: FillMapTarget): Boolean =
        linkAt(place)?.let { targetOf(place, it) }?.let(target::suits) == true

    /** Null when a `.sbsar` graph can't be rendered, which is said, or when nothing shows the material any more. */
    private suspend fun prepare(places: List<FillMapPlace>, target: FillMapTarget): PreparedFillMaps? {
        val source = target.material.substance ?: return layers.prepareFillMaps(target)
        val rendered = coroutineScope {
            val maps = async { layers.doc.trySubstance(source.file.name) { onStep -> SubstanceMaps.render(source, target.edge, onStep) } }
            val watch = launch {
                do delay(SETTLE_MS) while (places.any { isWanted(it, target) })
                maps.cancel()
            }
            try {
                maps.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                null.also { stale = true }
            } finally {
                watch.cancel()
            }
        }
        return rendered?.let { layers.prepareFillMaps(target) }
    }

    /** Every place in the looks that show where a material is. */
    private suspend fun linked(): Map<FillMapPlace, MaterialLink> = buildMap {
        for ((key, fill) in layers.fillConfigs) {
            if (layers.doc.shows(key.first)) fill.materialLink?.let { put(FillMapPlace(key.first, key.second), it) }
        }
        for (set in layers.shownSets) putAll(layers.maskMaterials(set))
    }

    private suspend fun linkAt(place: FillMapPlace): MaterialLink? = when (place.maskEffect) {
        null -> layers.fillConfigs[place.set to place.layerId]?.materialLink
        else -> layers.maskMaterials(place.set)[place]
    }

    /** What a place should show, or null when its material is missing or already shown in full. */
    private suspend fun targetOf(place: FillMapPlace, link: MaterialLink): FillMapTarget? {
        val material = layers.materials.find(link) ?: return null
        val detail = layers.fillMapDetail(place) ?: return null
        val limit = if (material.useGraph ||
            material.substance != null
        ) {
            layers.maxFillMapEdge.coerceAtMost(MAX_GRAPH_EDGE)
        } else {
            layers.maxFillMapEdge
        }
        val wanted = detail.wanted.coerceIn(ScenePaintLayers.MAT_MAP_SIZE, limit)
        val edge = material.substance?.let { substanceEdge(it, detail.edge, wanted) } ?: wanted
        if (edge == detail.edge) return null
        return FillMapTarget(material, edge, place.set.takeIf { material.meshMapKinds.isNotEmpty() })
    }

    /** A `.sbsar` graph shows small first, and then as fine as it can be made in a while. What a project was saved with stays. */
    private fun substanceEdge(source: SubstanceSource, now: Int, wanted: Int): Int = when {
        now < ScenePaintLayers.MAT_MAP_SIZE -> ScenePaintLayers.MAT_MAP_SIZE
        else -> maxOf(now, SubstanceMaps.affordableEdge(source, wanted.takeHighestOneBit().coerceAtMost(MAX_GRAPH_EDGE)))
    }

    private companion object {
        const val SETTLE_MS = 300L

        /** A graph keeps every node's texture as floats while it is evaluated: 64 MB for each node at this size. */
        const val MAX_GRAPH_EDGE = 2048
    }
}
