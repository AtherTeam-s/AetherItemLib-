package io.github.acatnight.aetheritem.core

import io.github.acatnight.aetheritem.core.affix.AffixPoolEntry
import io.github.acatnight.aetheritem.core.affix.AffixRoller
import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.core.api.*
import io.github.acatnight.aetheritem.core.script.*
import io.github.acatnight.aetheritem.core.stat.ModifierOp
import io.github.acatnight.aetheritem.core.stat.StatId
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import kotlin.random.Random

class AetherItemV12Test {

    @Test
    fun `deepMerge unions and deduplicates tags`() {
        val parent = ItemDataNode.fromAny(
            mapOf("tags" to listOf("weapon", "wand"), "display" to "rpg_wand_display"),
        ) as ItemDataNode.Compound
        val child = ItemDataNode.fromAny(
            mapOf("tags" to listOf("wand", "arcane_part")),
        ) as ItemDataNode.Compound

        val merged = parent.deepMerge(child)
        assertEquals(listOf("weapon", "wand", "arcane_part"), merged.getStringList("tags"))
        assertEquals("rpg_wand_display", merged.getString("display"))
    }

    @Test
    fun `affix roller filters tags, enforces group mutual exclusion, and uses rarity tiers`() {
        val pool = listOf(
            AffixPoolEntry(
                id = "blade_flat_a",
                stat = StatId.of("damage"),
                op = ModifierOp.FLAT,
                min = 1.0,
                max = 1.0,
                weight = 10.0,
                group = "offense_base",
                allowedTags = setOf("blade"),
                excludedTags = setOf("wand"),
                tiers = mapOf(ItemRarity.EPIC to (5.0 to 7.0)),
            ),
            AffixPoolEntry(
                id = "blade_flat_b",
                stat = StatId.of("damage"),
                op = ModifierOp.FLAT,
                min = 2.0,
                max = 2.0,
                weight = 10.0,
                group = "offense_base",
                allowedTags = setOf("blade"),
            ),
            AffixPoolEntry(
                id = "wand_mana",
                stat = StatId.of("mana_regen"),
                op = ModifierOp.FLAT,
                min = 3.0,
                max = 3.0,
                weight = 10.0,
                allowedTags = setOf("wand"),
            ),
        )

        val bladeRolled = AffixRoller.roll(ItemRarity.EPIC, pool, Random(42), itemTags = setOf("blade"))
        assertEquals(1, bladeRolled.size)
        assertTrue(bladeRolled[0].value in 5.0..7.0 || bladeRolled[0].value == 2.0)

        val wandRolled = AffixRoller.roll(ItemRarity.RARE, pool, Random(42), itemTags = setOf("wand"))
        assertEquals(1, wandRolled.size)
        assertEquals("affix:wand_mana", wandRolled[0].sourceId)
    }

    @Test
    fun `scripts codec validates triggers and parser extracts bindings`() {
        val validDef = ItemDataNode.fromAny(
            mapOf(
                "components" to mapOf(
                    "aetheritem:scripts" to mapOf(
                        "on_hit" to mapOf(
                            "script" to "scripts/bleed_strike.js",
                            "cooldown_ms" to 1500,
                            "chance" to 0.5,
                            "args" to mapOf("bonus" to 3),
                        ),
                    ),
                ),
            ),
        ) as ItemDataNode.Compound

        val scriptsComp = validDef.getCompound("components")!!.getCompound("aetheritem:scripts")!!
        val res = BuiltinComponentCodecs.AETHER_ITEM_SCRIPTS.decode(
            ComponentDecodeContext("aetheritem:scripts", "test_sword", scriptsComp, "test.yml"),
        )
        assertTrue(res is ComponentDecodeResult.Success)

        val parsed = ItemScriptParser.parse(validDef)
        val hit = parsed[ItemScriptTrigger.ON_HIT]
        assertNotNull(hit)
        assertEquals("scripts/bleed_strike.js", hit!!.scriptPath)
        assertEquals(1500L, hit.cooldownMs)
        assertEquals(0.5, hit.chance)
        assertEquals(3L, hit.args["bonus"])
    }

    @Test
    fun `js sandbox executes item script expression`() {
        val program = JsParser(JsLexer("function calc() { return ctx.bonus * 2 + 1; }").tokenize()).parseProgram()
        val interp = JsInterpreter()
        val env = interp.createRootEnv()
        env.define("ctx", mutableMapOf<String, Any?>("bonus" to 4))
        interp.load(program, env)
        val result = interp.invokeFunction("calc", emptyList(), env)
        assertEquals(9.0, result)
    }
}
