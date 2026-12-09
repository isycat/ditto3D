package com.isycat.ditto3d.viewport

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
