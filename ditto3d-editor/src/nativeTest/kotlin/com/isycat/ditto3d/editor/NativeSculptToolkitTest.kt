package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundaryDeformKind
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.SculptAdvancedBrushDabSpec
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

private const val NATIVE_GRID_RES = 20
private const val NATIVE_SPHERE_SUBDIV = 2
private const val NATIVE_TRIM_TOL = 0.08f
private const val NATIVE_MIN_VERTS = 10

class NativeSculptToolkitTest {
    @Test
    fun trimPivotVdmStencilBoundaryAndProjectWorkOnNative() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val sphere = actor.icosphere(radius = 1.0f, subdivisions = NATIVE_SPHERE_SUBDIV)
            actor.sculptToolkit.lineTrim(sphere, SculptTrimPlane(Vec3.ZERO, Vec3.UNIT_Y, fillCap = true))
            assertTrue(actor.objectInfo(sphere, "Trimmed").bounds.max.y <= NATIVE_TRIM_TOL)

            val pivot = assertNotNull(actor.sculptToolkit.computePivot(sphere, SculptPivotModeKind.UnmaskedCenter, Vec3.ZERO))
            assertTrue(actor.sculptToolkit.sculptTransform(sphere, SculptMaskedTransform(pivot = pivot, translate = Vec3(0f, 1f, 0f))) > 0)

            val grid = actor.grid(width = 4.0f, depth = 4.0f, columns = NATIVE_GRID_RES, rows = NATIVE_GRID_RES)
            assertTrue(
                actor.sculptToolkit.applyStampDab(
                    grid,
                    SculptStampDabSpec.Vdm(VdmStampPreset.Horn, Vec3.ZERO, Vec3.UNIT_Y, Vec3.UNIT_X, 1.0f, 0.8f),
                ) > NATIVE_MIN_VERTS,
            )
            assertTrue(
                actor.sculptToolkit.applyStampDab(
                    grid,
                    SculptStampDabSpec.Textured(
                        StencilStampPreset.Scales,
                        StencilMappingKind.Tiled,
                        Vec3.ZERO,
                        Vec3.UNIT_Y,
                        Vec3.UNIT_X,
                        1.0f,
                        0.8f,
                    ),
                ) > NATIVE_MIN_VERTS,
            )
            assertTrue(
                actor.sculptToolkit.applyBrushDab(
                    grid,
                    SculptAdvancedBrushDabSpec.Boundary(
                        Vec3(2.0f, 0f, 0f),
                        Vec3.UNIT_Y,
                        Vec3(0f, 0.5f, 0f),
                        1.0f,
                        0.8f,
                        BoundaryDeformKind.Bend,
                    ),
                ) > 0,
            )
        } finally {
            actor.close()
        }
    }
}
