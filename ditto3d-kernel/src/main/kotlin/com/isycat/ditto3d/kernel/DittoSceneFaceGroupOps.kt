package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout

private const val MAX_FACE_GROUPS = 256

fun DittoScene.detectUdimGrid(meshId: Long): Pair<Int, Int> = Arena.ofConfined().use { arena ->
    val colsSeg = arena.allocate(ValueLayout.JAVA_INT)
    val rowsSeg = arena.allocate(ValueLayout.JAVA_INT)
    val ok = (native.udimFaceGroup.dmMeshDetectUdimGrid.invokeExact(scenePtr, meshId, colsSeg, rowsSeg) as Int) != 0
    if (!ok) 1 to 1 else colsSeg.get(ValueLayout.JAVA_INT, 0L).coerceAtLeast(1) to rowsSeg.get(ValueLayout.JAVA_INT, 0L).coerceAtLeast(1)
}

fun DittoScene.assignFaceGroupFromSelection(meshId: Long, groupId: Int = 0): Pair<Int, Int> = Arena.ofConfined().use { arena ->
    val assignedSeg = arena.allocate(ValueLayout.JAVA_INT)
    val count = native.udimFaceGroup.dmMeshAssignFaceGroupFromSelection.invokeExact(scenePtr, meshId, groupId, assignedSeg) as Int
    assignedSeg.get(ValueLayout.JAVA_INT, 0L) to count
}

fun DittoScene.listFaceGroups(meshId: Long): List<FaceGroupInfo> = Arena.ofConfined().use { arena ->
    val idsSeg = arena.allocate(ValueLayout.JAVA_INT, MAX_FACE_GROUPS.toLong())
    val countsSeg = arena.allocate(ValueLayout.JAVA_INT, MAX_FACE_GROUPS.toLong())
    val n = native.udimFaceGroup.dmMeshListFaceGroups.invokeExact(scenePtr, meshId, idsSeg, countsSeg, MAX_FACE_GROUPS) as Int
    if (n <= 0) return emptyList()
    List(n) { i ->
        val off = i.toLong() * Int.SIZE_BYTES
        FaceGroupInfo(idsSeg.get(ValueLayout.JAVA_INT, off), countsSeg.get(ValueLayout.JAVA_INT, off))
    }
}

fun DittoScene.selectFaceGroup(meshId: Long, groupId: Int, add: Boolean = false): Int =
    native.udimFaceGroup.dmMeshSelectFaceGroup.invokeExact(scenePtr, meshId, groupId, if (add) 1 else 0) as Int

fun DittoScene.faceGroupAtTri(meshId: Long, triIndex: Int): Int =
    native.udimFaceGroup.dmMeshFaceGroupAtTri.invokeExact(scenePtr, meshId, triIndex) as Int
