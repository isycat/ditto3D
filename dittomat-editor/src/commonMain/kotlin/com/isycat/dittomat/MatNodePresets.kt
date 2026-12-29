package com.isycat.dittomat

/** Settings to start from, for the nodes whose parameters are hard to find by trying. */
internal fun builtInNodePresets(kind: MatGraphNodeKind): List<MatNodePreset> = BUILT_IN[kind].orEmpty()

private fun presets(kind: MatGraphNodeKind, vararg settings: Pair<String, List<Float>>) = kind to settings.map { (name, params) ->
    MatNodePreset(name, params.foldIndexed(MatGraphNode.defaultFor(0, kind, 0f, 0f)) { index, node, value -> node.withParam(index, value) })
}

private val BUILT_IN = mapOf(
    presets(
        MatGraphNodeKind.Weave,
        "Canvas" to listOf(0f, 20f, 20f, 0.06f, 0.8f, 0.5f),
        "Denim" to listOf(2f, 48f, 48f, 0.04f, 0.7f, 0.4f),
        "Linen" to listOf(0f, 40f, 34f, 0.18f, 0.9f, 0.7f),
        "Satin" to listOf(3f, 60f, 60f, 0.02f, 0.5f, 0.15f),
        "Basket" to listOf(1f, 12f, 12f, 0.1f, 1f, 0.2f),
    ),
    presets(
        MatGraphNodeKind.WoodGrain,
        "Oak" to listOf(14f, 0.3f, 1f, 0.05f, 0.8f),
        "Pine" to listOf(7f, 0.45f, 3f, 0.07f, 0.35f),
        "Walnut" to listOf(11f, 0.7f, 0f, 0.08f, 0.5f),
    ),
    presets(
        MatGraphNodeKind.Scratches,
        "Brushed" to listOf(400f, 0.4f, 1f, 0.001f, 0f, 2f),
        "Handling" to listOf(60f, 0.03f, 0.2f, 0.002f, 0f, 180f),
    ),
)
