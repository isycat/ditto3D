package com.isycat.ditto3d.core.brushes

/** ditto3D's own pattern for one that paintings of other programs name, or null without one. [settings] are those the painting changed. */
internal fun stockPattern(name: String, settings: Map<String, Float>): ScrapedPattern? {
    if (name != "grunge_concrete_burnt") return null
    val usual = ScrapedPattern()
    return ScrapedPattern(
        balance = settings["balance"] ?: usual.balance,
        contrast = settings["contrast"] ?: usual.contrast,
        turnVariation = settings["rotation_variation"] ?: usual.turnVariation,
        isInverted = (settings["invert"] ?: 0f) != 0f,
    )
}
