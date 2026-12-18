package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundaryDeformKind
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.SculptAdvancedBrushDabSpec
import com.isycat.ditto3d.core.SculptLassoTrimParams
import com.isycat.ditto3d.core.SculptMaskedTransform
import com.isycat.ditto3d.core.SculptPivotModeKind
import com.isycat.ditto3d.core.SculptStampDabSpec
import com.isycat.ditto3d.core.SculptTrimPlane
import com.isycat.ditto3d.core.StencilMappingKind
import com.isycat.ditto3d.core.StencilStampPreset
import com.isycat.ditto3d.core.VdmStampPreset
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val GRID_RES = 20
private const val SPHERE_SUBDIV = 2
private const val TRIM_BOUND_TOL = 0.08f
private const val MIN_STAMP_VERTS = 10
private const val SCRAPE_ANGLE_RAD = 1.05f
private const val DAB_RADIUS = 1.0f
private const val DAB_STRENGTH = 0.8f

class Ditto3dSculptToolkitTest {
    @Test
    fun trimSlicePivotAndMaskedTransformWorkOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val sphere = actor.icosphere(radius = 1.0f, subdivisions = SPHERE_SUBDIV)
            actor.sculptToolkit.lineTrim(sphere, SculptTrimPlane(Vec3.ZERO, Vec3.UNIT_Y, fillCap = true))
            val trimmedMaxY = actor.objectInfo(sphere, "LineTrimmed").bounds.max.y
            assertTrue(trimmedMaxY <= TRIM_BOUND_TOL, "Line trim must clip +Y half (maxY=$trimmedMaxY)")

            val boxSphere = actor.icosphere(radius = 1.0f, subdivisions = SPHERE_SUBDIV)
            val beforeTris = actor.objectInfo(boxSphere, "BoxSphere").triangleCount
            val afterBox = actor.sculptToolkit.boxTrim(boxSphere, Vec3(-2f, 0.2f, -2f), Vec3(2f, 2f, 2f))
            assertTrue(afterBox in 1 until beforeTris, "Box trim must remove upper triangles ($afterBox vs $beforeTris)")
            assertTrue(actor.objectInfo(boxSphere, "BoxSphere").bounds.max.y < 0.7f)

            val lassoSphere = actor.icosphere(radius = 1.0f, subdivisions = SPHERE_SUBDIV)
            val lassoBefore = actor.objectInfo(lassoSphere, "LassoSphere").triangleCount
            val poly = listOf(-0.6f to -0.6f, 0.6f to -0.6f, 0.6f to 0.6f, -0.6f to 0.6f)
            val afterLasso = actor.sculptToolkit.lassoTrim(
                lassoSphere,
                SculptLassoTrimParams(poly, Vec3.UNIT_X, Vec3.UNIT_Y, invert = false),
            )
            assertTrue(afterLasso in 1 until lassoBefore, "Lasso trim must remove interior tris ($afterLasso vs $lassoBefore)")
            assertTrue(beforeTris > 0)

            val projSphere = actor.icosphere(radius = 1.0f, subdivisions = SPHERE_SUBDIV)
            assertTrue(actor.sculptToolkit.lineProject(projSphere, Vec3.ZERO, Vec3.UNIT_Y) > 0)

            val pivSphere = actor.icosphere(radius = 1.0f, subdivisions = SPHERE_SUBDIV)
            val pivot = assertNotNull(actor.sculptToolkit.computePivot(pivSphere, SculptPivotModeKind.UnmaskedCenter, Vec3.ZERO))
            val moved = actor.sculptToolkit.sculptTransform(
                pivSphere,
                SculptMaskedTransform(pivot = pivot, translate = Vec3(0f, 1.0f, 0f)),
            )
            assertTrue(moved > 0)
            assertTrue(actor.objectInfo(pivSphere, "Moved").bounds.center.y > 0.8f)
        } finally {
            actor.close()
        }
    }

    @Test
    fun vdmStencilMultiPlaneScrapeBoundaryAndSceneProjectWorkOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val grid = actor.grid(width = 4.0f, depth = 4.0f, columns = GRID_RES, rows = GRID_RES)
            val vdmMod = actor.sculptToolkit.applyStampDab(
                grid,
                SculptStampDabSpec.Vdm(VdmStampPreset.Horn, Vec3.ZERO, Vec3.UNIT_Y, Vec3.UNIT_X, DAB_RADIUS, DAB_STRENGTH),
            )
            assertTrue(vdmMod > MIN_STAMP_VERTS, "VDM horn stamp must displace vertices ($vdmMod)")
            assertTrue(actor.objectInfo(grid, "VdmGrid").bounds.max.y > 0.05f)

            val texGrid = actor.grid(width = 4.0f, depth = 4.0f, columns = GRID_RES, rows = GRID_RES)
            val texMod = actor.sculptToolkit.applyStampDab(
                texGrid,
                SculptStampDabSpec.Textured(
                    StencilStampPreset.RakeLines,
                    StencilMappingKind.Rake,
                    Vec3.ZERO,
                    Vec3.UNIT_Y,
                    Vec3.UNIT_X,
                    DAB_RADIUS,
                    DAB_STRENGTH,
                ),
            )
            assertTrue(texMod > MIN_STAMP_VERTS, "Rake stencil dab must displace vertices ($texMod)")

            val scrapeGrid = actor.grid(width = 4.0f, depth = 4.0f, columns = GRID_RES, rows = GRID_RES)
            val scrape = SculptAdvancedBrushDabSpec.MultiPlaneScrape(
                Vec3.ZERO,
                Vec3.UNIT_Y,
                Vec3.UNIT_X,
                DAB_RADIUS,
                DAB_STRENGTH,
                SCRAPE_ANGLE_RAD,
            )
            assertTrue(actor.sculptToolkit.applyBrushDab(scrapeGrid, scrape) >= 0)

            val bndGrid = actor.grid(width = 4.0f, depth = 4.0f, columns = GRID_RES, rows = GRID_RES)
            val bnd = SculptAdvancedBrushDabSpec.Boundary(
                Vec3(2.0f, 0f, 0f),
                Vec3.UNIT_Y,
                Vec3(0f, 0.5f, 0f),
                DAB_RADIUS,
                DAB_STRENGTH,
                BoundaryDeformKind.Bend,
            )
            assertTrue(actor.sculptToolkit.applyBrushDab(bndGrid, bnd) > 0, "Boundary deform must move border verts")

            val target = actor.icosphere(radius = 1.5f, subdivisions = SPHERE_SUBDIV)
            val projGrid = actor.grid(width = 4.0f, depth = 4.0f, columns = GRID_RES, rows = GRID_RES)
            val proj = SculptAdvancedBrushDabSpec.SceneProject(target, Vec3.ZERO, Vec3(0f, -1f, 0f), DAB_RADIUS, DAB_STRENGTH, 4.0f)
            assertTrue(actor.sculptToolkit.applyBrushDab(projGrid, proj) > MIN_STAMP_VERTS)
        } finally {
            actor.close()
        }
    }
}
