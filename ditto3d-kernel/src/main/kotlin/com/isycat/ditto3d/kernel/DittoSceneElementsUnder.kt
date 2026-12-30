package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout

fun DittoSceneSurface.elementsUnderNdc(meshId: Long, query: ElementsUnderQuery): IntArray = Arena.ofConfined().use { arena ->
    scene.writeMat4(query.viewProjColMajor)
    val indices = arena.allocate(ValueLayout.JAVA_INT, query.most.toLong())
    val count = scene.native.surface.dmMeshElementsUnderNdc.invokeExact(
        scene.scenePtr,
        meshId,
        scene.mat4Buf,
        query.domain.code,
        query.place.ndcX,
        query.place.ndcY,
        query.place.reach,
        query.place.aspect,
        indices,
        query.most,
    ) as Int
    IntArray(count) { indices.getAtIndex(ValueLayout.JAVA_INT, it.toLong()) }
}
