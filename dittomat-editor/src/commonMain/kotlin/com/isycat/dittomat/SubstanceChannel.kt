package com.isycat.dittomat

import com.isycat.ditto3d.core.substance.SubstanceGraph
import com.isycat.ditto3d.core.substance.SubstanceOutput

/** What the outputs of a graph are to a material. */
enum class SubstanceChannel(vararg names: String) {
    BaseColor("basecolor", "albedo"),
    Diffuse("diffuse"),
    Height("height", "displacement", "bump"),
    Roughness("roughness"),
    Glossiness("glossiness", "gloss"),
    Metallic("metallic", "metalness", "metal"),
    Specular("specular"),
    Occlusion("ambientocclusion", "occlusion", "ao"),
    Emissive("emissive", "emission"),
    Opacity("opacity", "alpha"),
    Normal("normal"),
    ;

    private val names = names.toSet()

    companion object {
        /** By its usage, or by its name where the file gives none. */
        fun of(output: SubstanceOutput): SubstanceChannel? = output.usages.ifEmpty { listOf(output.id) }.firstNotNullOfOrNull { usage ->
            val plain = usage.lowercase().filter { it.isLetter() }
            entries.firstOrNull { plain in it.names }
        }
    }
}

/** Which output of a graph fills which channel, the first one if several could. A graph with none that is known shows its first picture. */
fun SubstanceGraph.channels(): Map<SubstanceChannel, String> {
    val known = LinkedHashMap<SubstanceChannel, String>()
    for (output in outputs) SubstanceChannel.of(output)?.let { channel -> if (channel !in known) known[channel] = output.id }
    val replaced = buildSet {
        if (SubstanceChannel.BaseColor in known) {
            add(SubstanceChannel.Diffuse)
            if (SubstanceChannel.Metallic in known) add(SubstanceChannel.Specular)
        }
        if (SubstanceChannel.Roughness in known) add(SubstanceChannel.Glossiness)
        // The surface makes its normals from the height.
        if (SubstanceChannel.Height in known) add(SubstanceChannel.Normal)
    }
    val used = known - replaced
    return used.ifEmpty { outputs.firstOrNull()?.let { mapOf(SubstanceChannel.BaseColor to it.id) }.orEmpty() }
}

/** The outputs that a material has no place for. */
fun SubstanceGraph.outputsWithoutPlace(): List<SubstanceOutput> {
    val channels = channels()
    return outputs.filter { output -> output.id !in channels.values && SubstanceChannel.of(output) == null } +
        outputs.filter { it.id == channels[SubstanceChannel.Normal] }
}
