package io.github.acatnight.aetheritem.core.loot

import io.github.acatnight.aetheritem.core.affix.ItemRarity
import kotlin.random.Random

data class LootEntry(
    val itemId: String,
    val weight: Double = 1.0,
    val minCount: Int = 1,
    val maxCount: Int = 1,
    val rarityWeights: Map<ItemRarity, Double> = DEFAULT_RARITY_WEIGHTS,
) {
    companion object {
        val DEFAULT_RARITY_WEIGHTS: Map<ItemRarity, Double> = mapOf(
            ItemRarity.COMMON to 60.0,
            ItemRarity.RARE to 25.0,
            ItemRarity.EPIC to 12.0,
            ItemRarity.LEGENDARY to 3.0,
        )
    }
}

data class LootTable(
    val id: String,
    val rolls: Int = 1,
    val chance: Double = 1.0,
    val entries: List<LootEntry>,
)

data class RolledDrop(
    val itemId: String,
    val amount: Int,
    val rarity: ItemRarity,
)

/**
 * Deterministic weighted loot table engine shared by `/ai loot`, Ariadne dungeon chests,
 * and MythicMobs death drops.
 */
object LootTableEngine {

    fun roll(table: LootTable, random: Random = Random.Default): List<RolledDrop> {
        if (table.entries.isEmpty() || table.rolls <= 0) return emptyList()
        if (table.chance < 1.0 && random.nextDouble() > table.chance.coerceAtLeast(0.0)) return emptyList()

        val valid = table.entries.filter { it.weight > 0.0 }
        if (valid.isEmpty()) return emptyList()
        val totalWeight = valid.sumOf { it.weight }

        val drops = mutableListOf<RolledDrop>()
        repeat(table.rolls) {
            val picked = pickWeighted(valid, totalWeight, random)
            val min = picked.minCount.coerceAtLeast(1)
            val max = picked.maxCount.coerceAtLeast(min)
            val amount = if (min == max) min else random.nextInt(min, max + 1)
            val rarity = pickRarity(picked.rarityWeights, random)
            drops += RolledDrop(picked.itemId, amount, rarity)
        }
        return drops
    }

    private fun pickWeighted(entries: List<LootEntry>, total: Double, random: Random): LootEntry {
        var r = random.nextDouble() * total
        for (e in entries) {
            r -= e.weight
            if (r <= 0.0) return e
        }
        return entries.last()
    }

    private fun pickRarity(weights: Map<ItemRarity, Double>, random: Random): ItemRarity {
        val valid = weights.entries.filter { it.value > 0.0 }
        if (valid.isEmpty()) return ItemRarity.COMMON
        val total = valid.sumOf { it.value }
        var r = random.nextDouble() * total
        for ((rarity, w) in valid) {
            r -= w
            if (r <= 0.0) return rarity
        }
        return valid.last().key
    }
}
