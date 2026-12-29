package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.CurveProfileKind
import com.isycat.ditto3d.core.MetaballElementSpec
import com.isycat.ditto3d.core.MetaballFieldSpec
import com.isycat.ditto3d.core.MetaballPrimKind
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.OrganicObjectData
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val NATIVE_MIN_TRIS = 40

class NativeOrganicBlockingTest {
    @Test
    fun bezierNurbsAndMetaballsWorkOnNative() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val bezier = Ditto3dOrganicBlocking.defaultBezierSpec()
            val curveId = actor.organic.evaluateBezierCurve(0L, bezier)
            assertTrue(curveId > 0L)
            assertEquals(curveId, actor.organic.evaluateBezierCurve(curveId, bezier.copy(profile = CurveProfileKind.Square)))
            assertTrue(actor.objectInfo(curveId, "Bezier").triangleCount > NATIVE_MIN_TRIS)

            val nurbsId = actor.organic.evaluateNurbsSurface(
                0L,
                Ditto3dOrganicBlocking.buildNurbsSpec(OrganicObjectData.Nurbs(domeHeight = 0.8f, centerWeight = 2.5f, res = 10)),
            )
            assertTrue(nurbsId > 0L && actor.objectInfo(nurbsId, "Nurbs").triangleCount > NATIVE_MIN_TRIS)

            val metaSpec = MetaballFieldSpec(
                elements = listOf(
                    MetaballElementSpec(MetaballPrimKind.Ball, Vec3(-0.35f, 0f, 0f), radius = 0.6f),
                    MetaballElementSpec(MetaballPrimKind.Capsule, Vec3(0f, 0f, 0f), Vec3(0f, 0.8f, 0f), radius = 0.45f),
                    MetaballElementSpec(MetaballPrimKind.Ball, Vec3(0f, 0f, 0.3f), radius = 0.4f, negative = true),
                ),
                threshold = 0.5f,
                voxelSize = 0.14f,
            )
            val metaId = actor.organic.evaluateMetaballField(0L, metaSpec)
            assertTrue(metaId > 0L && actor.objectInfo(metaId, "Meta").triangleCount > NATIVE_MIN_TRIS)
        } finally {
            actor.close()
        }
    }
}
