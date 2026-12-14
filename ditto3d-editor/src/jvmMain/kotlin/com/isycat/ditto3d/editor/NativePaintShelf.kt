package com.isycat.ditto3d.editor

import com.isycat.ditto3d.kernel.listLayers
import com.isycat.ditto3d.kernel.registerCustomChannel
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind

internal fun mapMaterialLayers(stack: com.isycat.ditto3d.kernel.DittoSceneMaterialStack): List<MaterialLayerItem> =
    stack.listLayers().map { info ->
        MaterialLayerItem(
            id = info.id,
            name = info.name,
            kind = if (info.kind == ScenePaintLayers.KIND_PAINT) "Paint" else "Fill",
            visible = info.visible,
            opacity = info.opacity,
            blendMode = info.blendMode,
            channelMask = info.channelMask,
            hasMask = info.hasMask,
        )
    }
