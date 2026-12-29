package com.isycat.ditto3d.kernel

private const val PAINT_CANNOT_FOLLOW = 5

/** How a voxel remesh ended. Except when [Done], the mesh and its paint are as they were. */
enum class RemeshOutcome(internal val status: Int) {
    Done(0),

    /** The voxels are so small that the mesh would have more faces than the kernel allows. */
    TooFine(2),

    /** The mesh has painted layers that cannot move to new UVs, because they are split into UDIM tiles. */
    PaintCannotFollow(PAINT_CANNOT_FOLLOW),
    Failed(-1),
}

/** [fittingVoxel] is a voxel size that would do, when the one asked for was [RemeshOutcome.TooFine]. */
class RemeshReport(val outcome: RemeshOutcome, val fittingVoxel: Float) {
    constructor(status: Int, fittingVoxel: Float) : this(
        RemeshOutcome.entries.find { it.status == status } ?: RemeshOutcome.Failed,
        fittingVoxel,
    )
}
