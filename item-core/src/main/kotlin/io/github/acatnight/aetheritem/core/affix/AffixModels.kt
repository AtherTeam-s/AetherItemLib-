package io.github.acatnight.aetheritem.core.affix

import io.github.acatnight.aetheritem.core.stat.DamageTag
import io.github.acatnight.aetheritem.core.stat.ModifierOp
import io.github.acatnight.aetheritem.core.stat.StatId
import io.github.acatnight.aetheritem.core.stat.StatModifier
import kotlin.math.roundToInt
import kotlin.random.Random

enum class ItemRarity(
    val displayName: String,
    val colorCode: String,
    val argbBorder: Int,
    val affixCount: Int,
) {
    COMMON("普通", "§f", 0xFFB0BEC5.toInt(), 0),
    RARE("精良", "§9", 0xFF38BDF8.toInt(), 1),
    EPIC("史诗", "§d", 0xFFC084FC.toInt(), 2),
    LEGENDARY("传说", "§6", 0xFFFBBF24.toInt(), 3);

    companion object {
        fun parse(raw: String?): ItemRarity =
            if (raw.isNullOrBlank()) COMMON
            else entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: COMMON
    }
}

data class AffixPoolEntry(
    val id: String,
    val stat: StatId,
    val op: ModifierOp,
    val min: Double,
    val max: Double,
    val requiredTags: Set<DamageTag> = emptySet(),
    val weight: Double = 1.0,
)

object AffixRoller {
    fun roll(rarity: ItemRarity, pool: List<AffixPoolEntry>, random: Random = Random.Default): List<StatModifier> {
        val targetCount = rarity.affixCount.coerceAtMost(pool.size)
        if (targetCount <= 0 || pool.isEmpty()) return emptyList()
        val remaining = pool.filter { it.weight > 0.0 }.toMutableList()
        val result = mutableListOf<StatModifier>()

        repeat(targetCount) {
            if (remaining.isEmpty()) return@repeat
            val totalWeight = remaining.sumOf { it.weight }
            var pick = random.nextDouble() * totalWeight
            var idx = remaining.lastIndex
            for (i in remaining.indices) {
                pick -= remaining[i].weight
                if (pick <= 0.0) {
                    idx = i
                    break
                }
            }
            val entry = remaining.removeAt(idx)
            val lo = minOf(entry.min, entry.max)
            val hi = maxOf(entry.min, entry.max)
            val raw = if (hi > lo) lo + random.nextDouble() * (hi - lo) else lo
            result += StatModifier(
                sourceId = "affix:${entry.id}",
                stat = entry.stat,
                requiredTags = entry.requiredTags,
                op = entry.op,
                value = (raw * 100.0).roundToInt() / 100.0,
            )
        }
        return result
    }

    fun formatModifier(mod: StatModifier): String {
        val sign = if (mod.value >= 0.0) "+" else ""
        val num = when (mod.op) {
            ModifierOp.FLAT -> {
                val r = (mod.value * 100.0).roundToInt() / 100.0
                if (r == r.toLong().toDouble()) "${sign}${r.toLong()}" else "${sign}${r}"
            }
            ModifierOp.ADDITIVE_PERCENT, ModifierOp.MULTIPLICATIVE_PERCENT -> "${sign}${(mod.value * 100.0).roundToInt()}%"
        }
        val tagPart = if (mod.requiredTags.isEmpty()) "" else " [${mod.requiredTags.joinToString(",") { it.id }}]"
        return "${mod.stat.id} $num$tagPart"
    }
}
