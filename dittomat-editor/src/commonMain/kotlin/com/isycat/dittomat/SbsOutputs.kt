package com.isycat.dittomat

private const val ROUGHNESS_SLOT = 2
private const val SRGB_INVERSE_EXPONENT = 1f / 2.2f
private const val GLOSSINESS = "glossiness"
private val COLOR_SLOTS = setOf(0, 6)

/** The usages of Substance, for the outputs of a material in their order. */
private val USAGES = listOf(
    setOf("basecolor", "diffuse"),
    setOf("metallic"),
    setOf("roughness", GLOSSINESS),
    setOf("height", "displacement"),
    setOf("normal"),
    setOf("ambientocclusion", "ao"),
    setOf("emissive", "emission"),
)

private val SbsOutput.names get() = (usages.ifEmpty { listOf(identifier) }).map { name -> name.filter { it.isLetter() }.lowercase() }

/** The channel of a material that this output belongs to. */
internal val SbsOutput.materialSlot: Int? get() = USAGES.indexOfFirst { usage -> names.any { it in usage } }.takeIf { it >= 0 }

internal val SbsGraph.materialSlots: Int get() = outputs.mapNotNull { it.materialSlot }.distinct().size

/**
 * Connects the outputs of the main graph to the channels of the material. [sources] are the nodes behind them.
 * Substance works with colors as the screen shows them, and ditto3D with linear ones.
 */
internal fun connectMaterial(
    graph: DittoMatGraphData,
    outputs: List<SbsOutput>,
    sources: Map<String, Int>,
    notes: MutableList<MatImportNote>,
): DittoMatGraphData {
    var connected = graph
    fun convert(source: Int, slot: Int, kind: MatGraphNodeKind, name: String): Int {
        val (added, id) = connected.addNode(kind, connected.outputX, connected.outputY + slot * CONVERSION_DISTANCE)
        connected = added.updateNode(id) { it.withInput(0, source).copy(name = name) }
        return id
    }

    val made = outputs.filter { (sources[it.uid] ?: -1) >= 0 }
    val isMaterial = made.any { it.materialSlot != null }
    for (output in made) {
        val slot = output.materialSlot ?: if (isMaterial) -1 else 0
        if (slot < 0 || connected.outputs[slot] >= 0) {
            notes += MatImportNote(MatImportIssue.Output, output.identifier)
            continue
        }
        var source = sources.getValue(output.uid)
        if (slot in COLOR_SLOTS) {
            source = convert(source, slot, MatGraphNodeKind.Levels, "sRGB to linear")
            connected = connected.updateNode(source) { it.withParam(1, SRGB_INVERSE_EXPONENT) }
        } else if (slot == ROUGHNESS_SLOT && GLOSSINESS in output.names) {
            source = convert(source, slot, MatGraphNodeKind.Invert, "Glossiness to roughness")
        }
        connected = connected.withOutput(slot, source)
    }
    return connected.copy(outputX = connected.outputX + OUTPUT_DISTANCE)
}

private const val CONVERSION_DISTANCE = 90f
internal const val OUTPUT_DISTANCE = 220f
