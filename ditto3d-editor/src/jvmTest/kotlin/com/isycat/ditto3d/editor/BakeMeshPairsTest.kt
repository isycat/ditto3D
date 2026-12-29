package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.kernel.BakeAoOcclusion
import kotlin.test.Test
import kotlin.test.assertEquals

class BakeMeshPairsTest {
    @Test
    fun detailedMeshIsFoundByName() {
        assertEquals("Rock_high", pairFor("Rock_low", "Tree_high", "Rock_high"))
        assertEquals("Rock High-Poly", pairFor("rock", "Rock Low-Poly", "Rock High-Poly"))
        assertEquals("rock_hp.001", pairFor("Rock_LP", "rock_hp.001"))
        assertEquals("ArmorHigh", pairFor("ArmorLow", "ArmorHigh"))
    }

    @Test
    fun unrelatedMeshesAndPlainWordsAreNotMangled() {
        assertEquals(null, pairFor("Rock_low", "Tree", "Tree_high", "Rock"))
        assertEquals(null, pairFor("Rock_low", "high", "Rock_low.001"))
        assertEquals(ParsedBakeName("halo", BakeNameRole.PLAIN), parseBakeName("halo"))
        assertEquals(ParsedBakeName("solo", BakeNameRole.PLAIN), parseBakeName("solo"))
        assertEquals(ParsedBakeName("bellow", BakeNameRole.PLAIN), parseBakeName("bellow"))
    }

    @Test
    fun matchAllPairsEveryPartAndBuildsSiblingAoOccluders() {
        val objects = listOf(
            mesh(1, "Barrel_low"),
            mesh(2, "Lid_low"),
            mesh(3, "Barrel_high"),
            mesh(4, "Lid_high.001"),
            mesh(5, "Lid_high.002"),
            mesh(6, "Stand"),
        )
        val pairs = matchAllBakePairs(objects)
        assertEquals(listOf("Barrel_low", "Lid_low"), pairs.map { it.low.name })
        assertEquals(listOf(3L), pairs[0].highs.map { it.id })
        assertEquals(listOf(4L, 5L), pairs[1].highs.map { it.id })
        assertEquals(listOf(4L, 5L), aoOccludersFor(pairs[0], objects, BakeAoOcclusion.ALWAYS))
        assertEquals(listOf(3L), aoOccludersFor(pairs[1], objects, BakeAoOcclusion.ALWAYS))
        assertEquals(emptyList(), aoOccludersFor(pairs[0], objects, BakeAoOcclusion.ONLY_SAME_NAME))
    }

    @Test
    fun cageMeshesMatchByNameAndNeverBecomeBakeTargetsOrOccluders() {
        val objects = listOf(
            mesh(1, "Armor_low"),
            mesh(2, "Armor_high"),
            mesh(3, "Armor_cage"),
            mesh(4, "Birdcage"),
            mesh(5, "HelmetLow"),
            mesh(6, "HelmetHigh"),
            mesh(7, "HelmetCage"),
        )
        assertEquals(ParsedBakeName("birdcage", BakeNameRole.PLAIN), parseBakeName("Birdcage"))
        assertEquals(ParsedBakeName("armor", BakeNameRole.CAGE), parseBakeName("Armor_cage"))
        assertEquals(ParsedBakeName("helmet", BakeNameRole.CAGE), parseBakeName("HelmetCage"))
        val pairs = matchAllBakePairs(objects)
        assertEquals(listOf("Armor_low", "HelmetLow"), pairs.map { it.low.name })
        assertEquals(3L, pairs[0].cage?.id)
        assertEquals(7L, pairs[1].cage?.id)
        assertEquals(listOf(6L), aoOccludersFor(pairs[0], objects, BakeAoOcclusion.ALWAYS))
        assertEquals(null, highPolySourceFor(mesh(3, "Armor_cage"), objects))
    }

    private fun pairFor(target: String, vararg others: String): String? =
        highPolySourceFor(mesh(0, target), others.mapIndexed { i, name -> mesh(i + 1L, name) })?.name

    private fun mesh(id: Long, name: String) = SceneObjectInfo(id = id, name = name)
}
