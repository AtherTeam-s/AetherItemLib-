package io.github.acatnight.aetheritem.core.stat

@JvmInline
value class DamageTag private constructor(val id: String) {
    override fun toString(): String = id
    companion object {
        fun of(raw: String): DamageTag = DamageTag(raw.trim().lowercase())
        val PHYSICAL = of("physical")
        val MAGIC = of("magic")
        val MELEE = of("melee")
        val RANGED = of("ranged")
        val FIRE = of("fire")
        val FROST = of("frost")
        val LIGHTNING = of("lightning")
        val SLASH = of("slash")
    }
}

@JvmInline
value class StatId private constructor(val id: String) {
    override fun toString(): String = id
    companion object {
        fun of(raw: String): StatId = StatId(raw.trim().lowercase())
        val DAMAGE = of("damage")
        val CRIT_CHANCE = of("crit_chance")
        val CRIT_MULTIPLIER = of("crit_multiplier")
        val ATTACK_SPEED = of("attack_speed")
        val MANA_MAX = of("mana_max")
        val MANA_REGEN = of("mana_regen")
    }
}

enum class ModifierOp {
    FLAT,
    ADDITIVE_PERCENT,
    MULTIPLICATIVE_PERCENT,
}

data class StatModifier(
    val sourceId: String,
    val stat: StatId,
    val requiredTags: Set<DamageTag> = emptySet(),
    val op: ModifierOp,
    val value: Double,
)

/**
 * Concise stat expression parser:
 * - "damage +6 [melee, fire]"
 * - "crit_chance +8%"
 * - "damage *1.15 [fire]"
 */
object StatExpressionParser {
    private val exprRegex = Regex(
        """^\s*([a-zA-Z0-9_]+)\s*([+\-*xX]?[0-9]+(?:\.[0-9]+)?)(%?)\s*(?:\[([^\]]*)])?\s*$""",
    )

    fun parse(sourceId: String, raw: String): StatModifier? {
        val match = exprRegex.matchEntire(raw) ?: return null
        val statName = match.groupValues[1]
        val numToken = match.groupValues[2]
        val hasPercent = match.groupValues[3] == "%"
        val tagsRaw = match.groupValues[4]

        val op: ModifierOp
        val value: Double
        if (numToken.startsWith("*") || numToken.startsWith("x") || numToken.startsWith("X")) {
            val numeric = numToken.substring(1).toDoubleOrNull() ?: return null
            op = ModifierOp.MULTIPLICATIVE_PERCENT
            value = if (hasPercent) numeric / 100.0 else (numeric - 1.0)
        } else {
            val numeric = numToken.toDoubleOrNull() ?: return null
            if (hasPercent) {
                op = ModifierOp.ADDITIVE_PERCENT
                value = numeric / 100.0
            } else {
                op = ModifierOp.FLAT
                value = numeric
            }
        }

        val requiredTags = if (tagsRaw.isBlank()) {
            emptySet()
        } else {
            tagsRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.mapTo(mutableSetOf()) { DamageTag.of(it) }
        }
        return StatModifier(sourceId, StatId.of(statName), requiredTags, op, value)
    }
}
