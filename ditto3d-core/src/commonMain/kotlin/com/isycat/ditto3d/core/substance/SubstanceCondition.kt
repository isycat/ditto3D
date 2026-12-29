package com.isycat.ditto3d.core.substance

/** Whether [setting] shows with the settings in [source]. One with a condition that can't be read shows. */
fun SubstanceGraph.shows(setting: SubstanceSetting, source: SubstanceSource): Boolean {
    if (setting.isSystem) return false
    if (setting.visibleIf.isBlank()) return true
    val holds = runCatching {
        Condition(setting.visibleIf) { id ->
            settings.firstOrNull { it.id == id }?.let { source.numbersOf(it).firstOrNull()?.toDouble() } ?: error("No setting $id")
        }.holds()
    }
    return holds.getOrDefault(true)
}

private val TOKEN = Regex("""\s*(input\s*\[\s*"([^"]*)"\s*]|input\.(\w+)|true|false|\d+(?:\.\d*)?|\.\d+|\|\||&&|[=!<>]=|[-+*/()<>!])""")

/** An expression such as `input["shadow"] > 0 && !input["flat"]`. True counts as 1, and everything but 0 as true. */
private class Condition(private val text: String, private val valueOf: (String) -> Double) {
    private var next = 0
    private var token: MatchResult? = read()

    fun holds(): Boolean = either().also { check(token == null) { "More than one expression" } } != 0.0

    private fun read(): MatchResult? {
        if (text.substring(next).isBlank()) return null
        return checkNotNull(TOKEN.matchAt(text, next)) { "Not an expression" }.also { next = it.range.last + 1 }
    }

    private fun take(vararg signs: String): String? = token?.groupValues?.get(1)?.takeIf { it in signs }?.also { token = read() }

    private fun either(): Double {
        var value = both()
        while (take("||") != null) value = (both() != 0.0 || value != 0.0).number
        return value
    }

    private fun both(): Double {
        var value = compared()
        while (take("&&") != null) value = (compared() != 0.0 && value != 0.0).number
        return value
    }

    private fun compared(): Double {
        val left = sum()
        val sign = take("==", "!=", "<=", ">=", "<", ">") ?: return left
        val order = left.compareTo(sum())
        return when (sign) {
            "==" -> order == 0
            "!=" -> order != 0
            "<=" -> order <= 0
            ">=" -> order >= 0
            "<" -> order < 0
            else -> order > 0
        }.number
    }

    private fun sum(): Double {
        var value = product()
        while (true) {
            value = if (take("+") != null) {
                value + product()
            } else if (take("-") != null) {
                value - product()
            } else {
                return value
            }
        }
    }

    private fun product(): Double {
        var value = single()
        while (true) {
            value = if (take("*") != null) {
                value * single()
            } else if (take("/") != null) {
                value / single()
            } else {
                return value
            }
        }
    }

    private fun single(): Double {
        if (take("!") != null) return (single() == 0.0).number
        if (take("-") != null) return -single()
        if (take("(") != null) return either().also { checkNotNull(take(")")) { "A bracket is open" } }
        val (word, id, plainId) = checkNotNull(token) { "Something is missing" }.destructured
        token = read()
        return when {
            word == "true" -> 1.0
            word == "false" -> 0.0
            word.startsWith("input") -> valueOf(id.ifEmpty { plainId })
            else -> word.toDouble()
        }
    }

    private val Boolean.number: Double get() = if (this) 1.0 else 0.0
}
