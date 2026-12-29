package com.isycat.ditto3d.kernel

import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Camera
import com.isycat.ditto3d.renderer.Channel
import com.isycat.ditto3d.renderer.Frame
import com.isycat.ditto3d.renderer.Glow
import com.isycat.ditto3d.renderer.Grid
import com.isycat.ditto3d.renderer.GridSpots
import com.isycat.ditto3d.renderer.Material
import com.isycat.ditto3d.renderer.MeshDraw
import com.isycat.ditto3d.renderer.OverlayVertices
import com.isycat.ditto3d.renderer.Overlays
import com.isycat.ditto3d.renderer.Shading

/** [GpuRenderFlags.shadingMode] holds the shading in its lowest byte and the displacement above it. */
private const val SHADING_BITS = 8
private const val DISPLACEMENT_STEPS = 10_000f

internal fun GpuFrameSpec.toFrame(): Frame = Frame(
    width = width,
    height = height,
    camera = Camera(
        viewProjection = camera.viewProj,
        position = camera.pos,
        viewDirection = camera.basis.viewDir,
        right = camera.basis.right,
        up = camera.basis.up,
        distance = camera.distance,
        orthographic = camera.ortho,
    ),
    background = Background(palette.topColor, palette.bottomColor, palette.glow?.let { Glow(it.color, it.center, it.reach) }),
    grid = Grid(
        step = grid.minorStep,
        fadeRadius = grid.fadeRadius,
        halfSize = grid.halfSize,
        centre = grid.centerXz,
        lines = palette.gridLineColor,
        axisX = palette.gridAxisXColor,
        axisZ = palette.gridAxisZColor,
        spots = grid.spots?.let(::GridSpots),
    ).takeIf { flags.showGrid },
    outline = palette.outlineColor,
    shading = Shading.entries[flags.shadingMode and ((1 shl SHADING_BITS) - 1)],
    // The first one is the lit surface.
    channel = Channel.entries.getOrNull(flags.channelSolo - 1),
    bloom = flags.bloom,
    displacement = (flags.shadingMode shr SHADING_BITS) / DISPLACEMENT_STEPS,
)

/** With a material for each slot of the mesh, because those that hide their backs need their own. */
internal fun GpuMeshDrawSpec.toDraw(slotCount: Int, hidesBacks: (Int) -> Boolean): MeshDraw = MeshDraw(
    mesh = meshId,
    materials = List(maxOf(slots.size, slotCount, 1)) { slot ->
        val look = slots.getOrNull(slot) ?: slots.firstOrNull() ?: GpuMaterialSlotSpec()
        Material(
            baseColour = look.baseTexKey,
            surface = look.aormTexKey,
            emission = look.emissiveTexKey,
            normal = look.normalTexKey,
            lobes = look.openPbrTexKey,
            columns = look.udimCols,
            rows = look.udimRows,
            hidesBacks = hidesBacks(slot),
            emissionStrength = look.hasGlowStrength,
        )
    },
    selected = selected,
    opacity = opacity,
)

internal fun GpuOverlayVerts.toOverlays(): Overlays = Overlays(
    triangles = OverlayVertices(depthTriVerts, generations.depthTris),
    planes = OverlayVertices(symPlaneVerts, generations.symPlanes),
    lines = OverlayVertices(depthLineVerts, generations.depthLines),
    points = OverlayVertices(depthPointVerts, generations.depthPoints),
    topLines = OverlayVertices(overlayLineVerts, generations.overlayLines),
    topPoints = OverlayVertices(overlayPointVerts, generations.overlayPoints),
)
