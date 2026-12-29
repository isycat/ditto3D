package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.CurveProfileKind
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.MetaballElementSpec
import com.isycat.ditto3d.core.MetaballFieldSpec
import com.isycat.ditto3d.core.MetaballPrimKind
import com.isycat.ditto3d.core.OrganicObjectData
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val MIN_ORGANIC_TRIS = 40
private const val META_VOXEL = 0.14f

class Ditto3dOrganicBlockingTest {
    @Test
    fun bezierCurveNurbsSurfaceAndAdditiveSubtractiveMetaballsWorkOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            // 1. 3D Cubic Bezier Spline with profile sweep + in-place live update!
            val bezier = Ditto3dOrganicBlocking.defaultBezierSpec()
            val curveId = actor.organic.evaluateBezierCurve(0L, bezier)
            assertTrue(curveId > 0L)
            val curveInfo1 = actor.objectInfo(curveId, "Bezier")
            assertTrue(curveInfo1.triangleCount > MIN_ORGANIC_TRIS, "Bezier tube must generate smooth tris")

            val updatedCurveId = actor.organic.evaluateBezierCurve(
                curveId,
                bezier.copy(profile = CurveProfileKind.Star, baseRadius = 0.25f),
            )
            assertEquals(curveId, updatedCurveId, "In-place update must keep the same mesh ID")
            assertTrue(actor.objectInfo(curveId, "Bezier").triangleCount > MIN_ORGANIC_TRIS)

            // 2. Rational NURBS surface evaluation + rational weight live update!
            val nurbsLow = Ditto3dOrganicBlocking.buildNurbsSpec(OrganicObjectData.Nurbs(domeHeight = 0.8f, centerWeight = 0.5f, res = 10))
            val nurbsId = actor.organic.evaluateNurbsSurface(0L, nurbsLow)
            assertTrue(nurbsId > 0L)
            val lowMaxY = actor.objectInfo(nurbsId, "Nurbs").bounds.max.y

            val nurbsHigh = Ditto3dOrganicBlocking.buildNurbsSpec(OrganicObjectData.Nurbs(domeHeight = 0.8f, centerWeight = 4.0f, res = 10))
            assertEquals(nurbsId, actor.organic.evaluateNurbsSurface(nurbsId, nurbsHigh))
            val highMaxY = actor.objectInfo(nurbsId, "Nurbs").bounds.max.y
            assertTrue(highMaxY > lowMaxY + 0.05f, "Higher NURBS weight must pull dome higher ($highMaxY vs $lowMaxY)")

            // 3. Additive & subtractive Metaball field via Surface Nets!
            val addSpec = MetaballFieldSpec(
                elements = listOf(
                    MetaballElementSpec(MetaballPrimKind.Ball, Vec3(-0.35f, 0f, 0f), radius = 0.6f),
                    MetaballElementSpec(MetaballPrimKind.Ball, Vec3(0.35f, 0f, 0f), radius = 0.6f),
                ),
                threshold = 0.5f,
                voxelSize = META_VOXEL,
            )
            val metaId = actor.organic.evaluateMetaballField(0L, addSpec)
            assertTrue(metaId > 0L)
            val addTris = actor.objectInfo(metaId, "Meta").triangleCount
            assertTrue(addTris > MIN_ORGANIC_TRIS)

            // Adding a subtractive negative metaball carves out the center cleanly in-place!
            val cutSpec = addSpec.copy(
                elements = addSpec.elements + MetaballElementSpec(
                    MetaballPrimKind.Ball,
                    Vec3(0f, 0f, 0.3f),
                    radius = 0.5f,
                    negative = true,
                ),
            )
            assertEquals(metaId, actor.organic.evaluateMetaballField(metaId, cutSpec))
            assertTrue(actor.objectInfo(metaId, "Meta").triangleCount > MIN_ORGANIC_TRIS)
        } finally {
            actor.close()
        }
    }
}
