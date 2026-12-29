package com.isycat.ditto3d.editor

/** An FBX with a square on one bone, which "Lift" takes from the floor to 4 m in two seconds and "Slide" 1 m aside in one. */
internal val LIFTED_SQUARE = """
    GlobalSettings: {
        Properties70: {
            P: "UnitScaleFactor", "double", "Number", "",100
        }
    }
    Objects: {
        Geometry: 10, "Geometry::", "Mesh" {
            Vertices: *12 { a: 0,0,0,1,0,0,1,0,-1,0,0,-1 }
            PolygonVertexIndex: *4 { a: 0,1,2,-4 }
        }
        Model: 11, "Model::Square", "Mesh" {
        }
        Model: 20, "Model::Hip", "LimbNode" {
        }
        Deformer: 12, "Deformer::", "Skin" {
        }
        Deformer: 13, "SubDeformer::", "Cluster" {
            Indexes: *4 { a: 0,1,2,3 }
            Weights: *4 { a: 1,1,1,1 }
        }
        ${stack(30, "Lift", seconds = 2, height = 4)}
        ${stack(40, "Slide", seconds = 1, height = 1)}
    }
    Connections: {
        C: "OO",11,0
        C: "OO",20,0
        C: "OO",10,11
        C: "OO",12,10
        C: "OO",13,12
        C: "OO",20,13
        ${links(30, "d|Y")}
        ${links(40, "d|X")}
    }
""".trimIndent()

private const val TICKS = 46_186_158_000L

private fun stack(id: Int, name: String, seconds: Int, height: Int) = """
    AnimationStack: $id, "AnimStack::$name", "" {
    }
    AnimationLayer: ${id + 1}, "AnimLayer::", "" {
    }
    AnimationCurveNode: ${id + 2}, "AnimCurveNode::T", "" {
    }
    AnimationCurve: ${id + 3}, "AnimCurve::", "" {
        KeyTime: *2 { a: 0,${TICKS * seconds} }
        KeyValueFloat: *2 { a: 0,$height }
    }
"""

private fun links(id: Int, axis: String) = """
    C: "OO",${id + 1},$id
    C: "OO",${id + 2},${id + 1}
    C: "OP",${id + 2},20,"Lcl Translation"
    C: "OP",${id + 3},${id + 2},"$axis"
"""
