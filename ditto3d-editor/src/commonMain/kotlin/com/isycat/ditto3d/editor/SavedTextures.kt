package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintedScene
import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.SavedLookTextures
import com.isycat.ditto3d.core.SavedTextureSet
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.PictureFile
import com.isycat.ditto3d.viewport.Texture2D

/** The pictures that a project keeps, and which of them each mesh shows. */
internal class SavedTextures(
    val files: List<PictureFile>,
    val byMesh: Map<Int, List<SavedTextureSet>>,
    val ofLooks: List<SavedLookTextures> = emptyList(),
)

/**
 * Collects the pictures that came with the models. [meshes] has the textures that each mesh of the project shows. Once its layers have
 * been changed it shows those, which are saved as paint. [looks] has the textures of the looks that don't show, by mesh and look.
 */
internal fun savedTextures(
    meshes: List<List<PbrTextureSet>?>,
    looks: Map<Pair<Int, Int>, List<PbrTextureSet>> = emptyMap(),
): SavedTextures {
    val files = LinkedHashMap<PictureFile, Int>()
    fun place(texture: Texture2D?): Int? = texture?.file?.let { file -> files.getOrPut(file) { files.size } }
    fun saved(slots: List<PbrTextureSet>): List<SavedTextureSet>? = slots.map { set ->
        SavedTextureSet(place(set.baseColor), place(set.aorm), place(set.emissive), place(set.normal), place(set.openPbr))
    }.takeIf { sets -> sets.any { it != SavedTextureSet() } }
    val byMesh = meshes.mapIndexedNotNull { ordinal, slots -> saved(slots.orEmpty())?.let { ordinal to it } }.toMap()
    val ofLooks = looks.mapNotNull { (place, slots) -> saved(slots)?.let { SavedLookTextures(place.first, place.second, it) } }
    return SavedTextures(files.keys.toList(), byMesh, ofLooks)
}

/** The textures of a project: those that show on a mesh, and those of its other looks. */
internal class RestoredTextures(val byMesh: Map<Long, List<PbrTextureSet>>, val ofLooks: List<Triple<Long, Int, List<PbrTextureSet>>>)

/** The textures of the meshes of a project, whose [ids] are in the order of the file. */
internal suspend fun restoredTextures(source: ProjectSource, project: PaintedScene, ids: List<Long>): RestoredTextures {
    var offset = project.offset
    val pictures = project.index.pictures.map { picture ->
        val bytes = source.read(offset, picture.length.toInt())
        offset += picture.length
        decodePicture(PictureFile(picture.name, bytes))
    }
    val sets = HashMap<SavedTextureSet, PbrTextureSet>()
    val levelled = LevelSurfaces()
    suspend fun restored(slots: List<SavedTextureSet>) = slots.map { saved ->
        sets.getOrPut(saved) {
            fun picture(place: Int?) = place?.let { pictures[it] }
            PbrTextureSet(
                baseColor = picture(saved.baseColor),
                aorm = levelled.of(picture(saved.aorm)),
                emissive = picture(saved.emissive),
                normal = picture(saved.normal),
                openPbr = picture(saved.openPbr),
            ).withNamedGlow()
        }
    }
    return RestoredTextures(
        byMesh = project.index.textures.entries.associate { (ordinal, slots) -> ids[ordinal] to restored(slots) },
        ofLooks = project.index.lookTextures.map { Triple(ids[it.mesh], it.look, restored(it.slots)) },
    )
}
