package com.isycat.ditto3d.viewport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PbrTextureSetTest {
    @Test
    fun matchesBumblebearPandaBodyAndBarrelAccessoriesSlots() {
        val pngs = listOf(
            "bumlebear_accessories_AORM.png",
            "bumlebear_accessories_BaseColor.png",
            "bumlebear_accessories_Emissive.png",
            "bumlebear_accessories_Normal.png",
            "bumlebear_main_AORM.png",
            "bumlebear_main_BaseColor.png",
            "bumlebear_main_Normal.png",
        )
        val resolved = PbrTextureSet.resolveSlotGroupKeys(
            modelFileName = "bumlebear.fbx",
            pngFileNames = pngs,
            materialNames = listOf("MI_bumblebear", "MI_bumblebear_accessories"),
        )
        assertEquals(listOf("bumlebear_main", "bumlebear_accessories"), resolved)
    }

    private val creature = listOf("eye_red.png", "wolf_main_AORM.png", "wolf_main_BaseColor.png", "wolf_main_Normal.png")

    private fun creatureSlots(vararg names: String) = PbrTextureSet.resolveSlotGroupKeys("wolf.fbx", creature, names.toList())

    @Test
    fun aSlotWithoutPicturesGetsNoLeftoverOnes() {
        assertEquals(listOf("wolf_main", null), creatureSlots("MI_grey_wolf", "MI_grey_wolf_outline"))
        assertEquals(listOf(null, "wolf_main"), creatureSlots("eye", "wolf"))
        assertEquals(listOf("wolf_main", null), creatureSlots("main", "outline"))
    }

    @Test
    fun slotsThatNothingTellsApartShareThePictures() {
        assertEquals(listOf("wolf_main", "wolf_main"), creatureSlots("lambert1", "lambert2"))
    }

    @Test
    fun picturesOfAnotherModelInTheFolderAreLeftAlone() {
        val pictures = listOf("rock_BaseColor.png", "tree_BaseColor.png")
        assertEquals(listOf("tree"), PbrTextureSet.resolveSlotGroupKeys("tree.fbx", pictures, listOf("Material")))
    }

    private fun surfaceOf(vararg pictures: String): String? {
        val read = HashMap<Texture2D, String>()
        val sets = PbrTextureSet.discoverMaterialSlots("rock.fbx", pictures.toList(), listOf("rock")) { name ->
            Texture2D(1, 1).also { read[it] = name }
        }
        return read[sets.single().textures.aorm]
    }

    @Test
    fun aNormalMapIsNoOcclusionRoughnessMetalMap() {
        assertNull(surfaceOf("platform_BaseColor.png", "platform_Normal.png"))
        for (name in listOf("rock_ORM.png", "rock_orm_2k.png", "rockORM.png", "rock_AORM.png")) {
            assertEquals(name, surfaceOf(name))
        }
    }
}
