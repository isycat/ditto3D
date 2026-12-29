package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.LayerFilterBytes
import com.isycat.ditto3d.core.MaskEffectBytes
import com.isycat.ditto3d.kernel.layerFilters
import com.isycat.ditto3d.kernel.layerHierarchyAt
import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.maskEffects
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind

internal fun mapMaterialLayers(stack: com.isycat.ditto3d.kernel.DittoSceneMaterialStack): List<MaterialLayerItem> =
    stack.listLayers().mapIndexed { index, info ->
        val hierarchy = stack.layerHierarchyAt(index)
        MaterialLayerItem(
            id = info.id,
            name = info.name,
            kind = ScenePaintLayers.kindLabel(info.kind),
            visible = info.visible,
            opacity = info.opacity,
            blendMode = info.blendMode,
            channelMask = info.channelMask,
            hasMask = info.hasMask,
            depth = hierarchy.depth,
            parentGroupId = hierarchy.parentGroupId,
            anchorName = hierarchy.anchorName,
            maskEffects = MaskEffectBytes.decode(stack.maskEffects(info.id)),
            filters = LayerFilterBytes.decode(stack.layerFilters(info.id)),
        )
    }
