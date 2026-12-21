package io.github.acatnight.aetheritem.core

import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.core.api.*
import io.github.acatnight.aetheritem.core.binding.BindType
import io.github.acatnight.aetheritem.core.loot.LootEntry
import io.github.acatnight.aetheritem.core.loot.LootTable
import io.github.acatnight.aetheritem.core.loot.LootTableEngine
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import kotlin.random.Random

class AetherItemV11Test {

    @Test
    fun `binding rules block trading on soulbound and bound BoE items`() {
        assertTrue(BindType.isTradable(BindType.NONE, null))
        assertTrue(BindType.isTradable(BindType.EQUIP, null))
        assertFalse(BindType.isTradable(BindType.EQUIP, "player-uuid"))
        assertFalse(BindType.isTradable(BindType.PICKUP, null))
        assertFalse(BindType.isTradable(BindType.ACCOUNT, null))
        assertFalse(BindType.isTradable(BindType.SOULBOUND, null))
    }

    @Test
    fun `loot table engine produces deterministic weighted drops`() {
        val table = LootTable(
            id = "starter_drops",
            rolls = 3,
            chance = 1.0,
            entries = listOf(
                LootEntry("iron_shortsword", weight = 70.0, minCount = 1, maxCount = 2),
                LootEntry("apprentice_wand", weight = 30.0, minCount = 1, maxCount = 1, rarityWeights = mapOf(ItemRarity.EPIC to 1.0)),
            ),
        )
        val drops = LootTableEngine.roll(table, Random(42))
        assertEquals(3, drops.size)
        assertTrue(drops.all { it.amount in 1..2 })
    }

    @Test
    fun `binding and aetherattr stats codecs validate schemas`() {
        val okBind = ItemDataNode.fromAny(mapOf("type" to "SOULBOUND")) as ItemDataNode.Compound
        assertTrue(
            BuiltinComponentCodecs.AETHER_ITEM_BINDING.decode(
                ComponentDecodeContext("aetheritem:binding", "test", okBind, "test"),
            ) is ComponentDecodeResult.Success,
        )
        val badBind = ItemDataNode.fromAny(mapOf("type" to "INVALID")) as ItemDataNode.Compound
        assertTrue(
            BuiltinComponentCodecs.AETHER_ITEM_BINDING.decode(
                ComponentDecodeContext("aetheritem:binding", "test", badBind, "test"),
            ) is ComponentDecodeResult.Failure,
        )

        val okStats = ItemDataNode.fromAny(mapOf("attack_damage" to 12, "crit_chance" to "+10%")) as ItemDataNode.Compound
        assertTrue(
            BuiltinComponentCodecs.AETHER_ATTR_STATS.decode(
                ComponentDecodeContext("aetherattr:stats", "test", okStats, "test"),
            ) is ComponentDecodeResult.Success,
        )
    }
}
