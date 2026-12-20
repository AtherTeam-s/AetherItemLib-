package io.github.acatnight.aetheritem.core

import io.github.acatnight.aetheritem.core.affix.AffixPoolEntry
import io.github.acatnight.aetheritem.core.affix.AffixRoller
import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.core.api.ItemDataNode
import io.github.acatnight.aetheritem.core.api.RenderEntryRenderer
import io.github.acatnight.aetheritem.core.config.DisplayTemplateRenderer
import io.github.acatnight.aetheritem.core.stat.DamageTag
import io.github.acatnight.aetheritem.core.stat.ModifierOp
import io.github.acatnight.aetheritem.core.stat.StatExpressionParser
import io.github.acatnight.aetheritem.core.stat.StatId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AetherItemCoreTest {

    @Test
    fun `deepMerge inherits group defaults cleanly`() {
        val group = ItemDataNode.fromAny(
            mapOf(
                "display" to "rpg_weapon",
                "components" to mapOf(
                    "aetherrpg:grid" to mapOf("category" to "weapon", "weight" to 1),
                ),
            ),
        ) as ItemDataNode.Compound

        val item = ItemDataNode.fromAny(
            mapOf(
                "icon" to "minecraft:iron_sword",
                "components" to mapOf(
                    "aetherrpg:grid" to mapOf("shape" to listOf("1", "1", "1")),
                ),
            ),
        ) as ItemDataNode.Compound

        val merged = group.deepMerge(item)
        assertEquals("rpg_weapon", merged.getString("display"))
        assertEquals("minecraft:iron_sword", merged.getString("icon"))
        val grid = merged.getCompound("components")?.getCompound("aetherrpg:grid")
        assertNotNull(grid)
        assertEquals("weapon", grid.getString("category"))
        assertEquals(listOf("1", "1", "1"), grid.getStringList("shape"))
    }

    @Test
    fun `display template renderer expands mapper and custom entries`() {
        val vars = DisplayTemplateRenderer.evaluateDataMapper(
            mapper = mapOf(
                "crit_pct" to "percent({crit}, 1)",
                "dur_bar" to "bar({dur}, {max_dur}, 10)",
            ),
            rawVars = mapOf("item_name" to "裂星巨剑", "crit" to 0.25, "dur" to 50, "max_dur" to 100),
        )
        assertEquals("25%", vars["crit_pct"])
        assertEquals("§a|||||§8|||||", vars["dur_bar"])

        val lore = DisplayTemplateRenderer.renderLore(
            templateLines = listOf(
                "武器: {item_name}",
                "暴击: {crit_pct}",
                "<aetherrpg:affixes>",
            ),
            vars = vars,
            itemId = "star_greatsword",
            definition = ItemDataNode.Compound(emptyMap()),
            instanceData = emptyMap(),
            renderEntries = mapOf(
                "aetherrpg:affixes" to RenderEntryRenderer { listOf("§b✦ damage +4") },
            ),
        )
        assertEquals(listOf("武器: 裂星巨剑", "暴击: 25%", "§b✦ damage +4"), lore)
    }

    @Test
    fun `stat expression parser and affix roller work with open tags`() {
        val mod = StatExpressionParser.parse("src", "damage *1.20 [void]")
        assertNotNull(mod)
        assertEquals(ModifierOp.MULTIPLICATIVE_PERCENT, mod.op)
        assertEquals(0.20, mod.value, 1e-6)
        assertEquals(setOf(DamageTag.of("void")), mod.requiredTags)

        val pool = listOf(
            AffixPoolEntry("dmg", StatId.DAMAGE, ModifierOp.FLAT, 2.0, 5.0),
            AffixPoolEntry("crit", StatId.CRIT_CHANCE, ModifierOp.FLAT, 0.03, 0.09),
        )
        val rolled = AffixRoller.roll(ItemRarity.EPIC, pool, Random(1))
        assertEquals(2, rolled.size)
        assertTrue(rolled.all { it.sourceId.startsWith("affix:") })
    }
}
