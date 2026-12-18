package com.isycat.ditto3d.kernel

import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.StructLayout
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/** Panama FFM downcalls for 3D-Print Manifold Audit/Repair, dittoCAD Bridge & Game-Asset Weighting (`D3D-39`). */
class DittoMeshProductionNative internal constructor(private val linker: Linker, private val lookup: SymbolLookup) {
    private fun downcall(name: String, descriptor: FunctionDescriptor): MethodHandle = linker.downcallHandle(
        lookup.find(name).orElseThrow { UnsatisfiedLinkError("Missing dittomesh symbol: $name") },
        descriptor,
    )

    val dmMeshAuditStats: MethodHandle = downcall(
        "dm_mesh_audit_stats",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
    )

    val dmMeshRepairManifold: MethodHandle = downcall(
        "dm_mesh_repair_manifold",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_FLOAT),
    )

    val dmCadProvenanceOfFace: MethodHandle = downcall(
        "dm_cad_provenance_of_face",
        FunctionDescriptor.of(CAD_FACE_REF_LAYOUT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )

    val dmCadSelectByFace: MethodHandle = downcall(
        "dm_cad_select_by_face",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_INT,
        ),
    )

    val dmWeightMirrorGroup: MethodHandle = downcall(
        "dm_weight_mirror_group",
        FunctionDescriptor.of(
            ValueLayout.JAVA_INT,
            ValueLayout.ADDRESS,
            ValueLayout.JAVA_LONG,
            ValueLayout.JAVA_SHORT,
            ValueLayout.JAVA_SHORT,
            ValueLayout.JAVA_INT,
        ),
    )

    val dmWeightTransfer: MethodHandle = downcall(
        "dm_weight_transfer",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG),
    )

    val dmWeightNormalizeAll: MethodHandle = downcall(
        "dm_weight_normalize_all",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )

    val dmWeightLimitTotal: MethodHandle = downcall(
        "dm_weight_limit_total",
        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT),
    )

    companion object {
        val CAD_FACE_REF_LAYOUT: StructLayout = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("body_id"),
            ValueLayout.JAVA_INT.withName("face_id"),
            ValueLayout.JAVA_INT.withName("_pad"),
        )
    }
}
