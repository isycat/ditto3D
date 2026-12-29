package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.kernel.BakeAoOcclusion

private val NUMERIC_SUFFIX = Regex("""[._]\d+$""")
private val POLY_SUFFIX = Regex("""[ _-]?poly$""", RegexOption.IGNORE_CASE)
private val SEPARATED_ROLE_SUFFIX = Regex("""[ _.-]+(low|high|cage|lo|hi|lp|hp)$""", RegexOption.IGNORE_CASE)
private val CAMEL_ROLE_SUFFIX = Regex("""(?<=[a-z])(Low|High|Cage)$""")
private val HIGH_SUFFIXES = setOf("high", "hi", "hp")

internal enum class BakeNameRole { LOW, HIGH, CAGE, PLAIN }

internal data class ParsedBakeName(val stem: String, val role: BakeNameRole)

internal data class BakePartPair(val low: SceneObjectInfo, val highs: List<SceneObjectInfo>, val cage: SceneObjectInfo? = null)

/** Parses a mesh name into its base stem and `_low` / `_high` / `_cage` role without mangling words like "halo" or "birdcage". */
internal fun parseBakeName(name: String): ParsedBakeName {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return ParsedBakeName("", BakeNameRole.PLAIN)
    val withoutNum = trimmed.replace(NUMERIC_SUFFIX, "")
    val withoutPoly = stripPolySuffix(withoutNum)
    val roleMatch = SEPARATED_ROLE_SUFFIX.find(withoutPoly) ?: CAMEL_ROLE_SUFFIX.find(withoutPoly)
    if (roleMatch != null) {
        val stem = withoutPoly.take(roleMatch.range.first).trimEnd(' ', '_', '-', '.')
        if (stem.isNotEmpty()) {
            val token = roleMatch.groupValues[1].lowercase()
            val role = when {
                token == "cage" -> BakeNameRole.CAGE
                token in HIGH_SUFFIXES -> BakeNameRole.HIGH
                else -> BakeNameRole.LOW
            }
            return ParsedBakeName(stem.lowercase(), role)
        }
    }
    return ParsedBakeName(trimmed.lowercase(), BakeNameRole.PLAIN)
}

private fun stripPolySuffix(value: String): String {
    val match = POLY_SUFFIX.find(value) ?: return value
    val prefix = value.take(match.range.first)
    return if (SEPARATED_ROLE_SUFFIX.containsMatchIn(prefix) || CAMEL_ROLE_SUFFIX.containsMatchIn(prefix)) prefix else value
}

/** Whether [name] carries a high-poly suffix (`_high`, `_hp`, `High-Poly`, `ArmorHigh`, etc.). */
internal fun isHighPolyName(name: String): Boolean = parseBakeName(name).role == BakeNameRole.HIGH

/** Whether [name] carries a cage suffix (`_cage`, `ArmorCage`, `helmet_cage.001`, etc.). */
internal fun isCageName(name: String): Boolean = parseBakeName(name).role == BakeNameRole.CAGE

/** All high-poly meshes whose name marks them as detailed versions of [target] (e.g. `Rock_high`, `Rock_hp.001`). */
internal fun highPolySourcesFor(target: SceneObjectInfo, others: List<SceneObjectInfo>): List<SceneObjectInfo> {
    val parsed = parseBakeName(target.name)
    if (parsed.stem.isEmpty() || parsed.role == BakeNameRole.HIGH || parsed.role == BakeNameRole.CAGE) return emptyList()
    return others.filter { other ->
        other.id != target.id &&
            parseBakeName(other.name).let { it.role == BakeNameRole.HIGH && it.stem == parsed.stem }
    }
}

/** The first mesh whose name marks it as the detailed version of [target], such as "Rock_high" for "Rock_low" or "Rock". */
internal fun highPolySourceFor(target: SceneObjectInfo, others: List<SceneObjectInfo>): SceneObjectInfo? =
    highPolySourcesFor(target, others).firstOrNull()

/** The `_cage` mesh whose base name matches [target], such as "Rock_cage" for "Rock_low" or "Rock". */
internal fun cageMeshFor(target: SceneObjectInfo, others: List<SceneObjectInfo>): SceneObjectInfo? {
    val parsed = parseBakeName(target.name)
    if (parsed.stem.isEmpty() || parsed.role == BakeNameRole.HIGH || parsed.role == BakeNameRole.CAGE) return null
    return others.firstOrNull { other ->
        other.id != target.id &&
            parseBakeName(other.name).let { it.role == BakeNameRole.CAGE && it.stem == parsed.stem }
    }
}

/** Pairs every non-high, non-cage mesh in [objects] that has one or more matching `_high` counterparts by base name. */
internal fun matchAllBakePairs(objects: List<SceneObjectInfo>): List<BakePartPair> {
    val parsed = objects.map { it to parseBakeName(it.name) }
    val highsByStem = HashMap<String, MutableList<SceneObjectInfo>>()
    val cageByStem = HashMap<String, SceneObjectInfo>()
    for ((obj, info) in parsed) {
        if (info.stem.isEmpty()) continue
        when (info.role) {
            BakeNameRole.HIGH -> highsByStem.getOrPut(info.stem) { mutableListOf() }.add(obj)
            BakeNameRole.CAGE -> if (info.stem !in cageByStem) cageByStem[info.stem] = obj
            BakeNameRole.LOW, BakeNameRole.PLAIN -> Unit
        }
    }
    return parsed.mapNotNull { (candidate, info) ->
        if (info.stem.isEmpty() || info.role == BakeNameRole.HIGH || info.role == BakeNameRole.CAGE) return@mapNotNull null
        val highs = highsByStem[info.stem]?.filter { it.id != candidate.id }.orEmpty()
        if (highs.isEmpty()) null else BakePartPair(candidate, highs, cageByStem[info.stem]?.takeIf { it.id != candidate.id })
    }
}

/** Sibling mesh IDs that cast AO / bent-normal occlusion onto [pair] without contaminating its transfer maps. */
internal fun aoOccludersFor(pair: BakePartPair, allObjects: List<SceneObjectInfo>, aoOcclusion: BakeAoOcclusion): List<Long> {
    if (aoOcclusion == BakeAoOcclusion.ONLY_SAME_NAME) return emptyList()
    val ownIds = buildSet {
        add(pair.low.id)
        pair.highs.forEach { add(it.id) }
        pair.cage?.let { add(it.id) }
    }
    val siblingHighs = allObjects.filter { it.id !in ownIds && isHighPolyName(it.name) }.map { it.id }
    if (pair.highs.isNotEmpty()) return siblingHighs
    return allObjects.filter { it.id !in ownIds && !isHighPolyName(it.name) && !isCageName(it.name) }.map { it.id }
}
