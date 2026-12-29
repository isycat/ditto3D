package com.isycat.ditto3d.editor

import com.isycat.ditto3d.viewport.PbrTextureSet

/** What a set shows, which is what its mesh came with until it is painted. */
internal fun ScenePaintLayers.texturesOf(set: PaintSet): PbrTextureSet? = when {
    !doc.shows(set) -> restingTextures[set]?.firstOrNull { it.hasAny }
    else -> doc.texturesByMesh[set.mesh].orEmpty().let { shown -> shown.getOrNull(set.slot ?: 0) ?: shown.singleOrNull() }
}

/** The pictures that a model came with, while a set shows those and not its layers. */
internal fun ScenePaintLayers.picturesOf(set: PaintSet): PbrTextureSet? = texturesOf(set)?.takeIf { shown ->
    with(shown) { listOf(baseColor, aorm, emissive, normal, openPbr) }.any { it?.file != null }
}

/** The textures of a mesh for each of its materials once [set] shows [textures], or null if another look shows. */
internal fun SceneEditorDocument.texturesWith(set: PaintSet, textures: PbrTextureSet): List<PbrTextureSet>? {
    if (!shows(set)) return null
    if (set.slot == null) return listOf(textures)
    if (state.objectById(set.mesh) == null) return null
    val now = texturesByMesh[set.mesh].orEmpty()
    return shownPaintSets(set.mesh).indices.map { slot ->
        if (slot == set.slot) textures else now.getOrNull(slot) ?: now.singleOrNull() ?: PbrTextureSet()
    }
}

/** Whether these are the very same textures, whatever has been painted on them since. */
internal fun List<PbrTextureSet>?.isSameAs(other: List<PbrTextureSet>): Boolean =
    this != null && size == other.size && indices.all { this[it] === other[it] }

/** [shown], the textures of a mesh, with the custom channel that is looked at in place of the color. */
internal fun SceneEditorDocument.soloTextures(mesh: Long, shown: List<PbrTextureSet>): List<PbrTextureSet> {
    val sets = shownPaintSets(mesh)
    if (sets.none { it in customSoloTextures }) return shown
    return List(maxOf(shown.size, sets.size)) { at ->
        val textures = shown.getOrNull(at) ?: PbrTextureSet()
        customSoloTextures[sets.getOrElse(at) { sets.first() }]?.let { textures.copy(baseColor = it) } ?: textures
    }
}

/** Shows the textures of a set on its mesh, unless another look shows there. */
internal fun ScenePaintLayers.attachTexture(set: PaintSet, textures: PbrTextureSet) {
    doc.texturesWith(set, textures)?.let { showTextures(set.mesh, it) }
    shownSteps.mayHaveChanged()
}

/** Takes the textures of [sets] out of their rest: what they came with, or else what is painted. */
internal suspend fun ScenePaintLayers.restedTextures(sets: List<PaintSet>): List<PbrTextureSet> = sets.flatMap { set ->
    restingTextures.remove(set) ?: listOf(if (hasLayers(set)) readStack(set).second else PbrTextureSet())
}

/** Keeps the textures of each material that a look came with until it shows. A material that came with none shows its layers. */
internal fun ScenePaintLayers.restTextures(sets: List<PaintSet>, slots: List<PbrTextureSet>) {
    for (set in sets) {
        val own = if (set.slot == null) slots else listOfNotNull(slots.getOrNull(set.slot))
        if (own.any { it.hasAny }) restingTextures[set] = own
    }
}
