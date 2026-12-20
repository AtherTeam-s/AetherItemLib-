package io.github.acatnight.aetheritem.core

import io.github.acatnight.aetheritem.core.api.*
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BuiltinComponentCodecsTest {

    @Test
    fun `aether visual codec accepts valid visual config`() {
        val node = ItemDataNode.fromAny(
            mapOf("model" to "aether:swords/iron_shortsword", "scale" to 1.2, "trail_color" to "#FFE066", "custom_model_data" to 1001),
        ) as ItemDataNode.Compound
        val res = BuiltinComponentCodecs.AETHER_VISUAL.decode(
            ComponentDecodeContext("aether:visual", "iron_shortsword", node, "test"),
        )
        assertTrue(res is ComponentDecodeResult.Success)
    }

    @Test
    fun `aether visual codec rejects bad color and negative scale`() {
        val node = ItemDataNode.fromAny(
            mapOf("scale" to -1.0, "trail_color" to "gold"),
        ) as ItemDataNode.Compound
        val res = BuiltinComponentCodecs.AETHER_VISUAL.decode(
            ComponentDecodeContext("aether:visual", "bad", node, "test"),
        )
        assertTrue(res is ComponentDecodeResult.Failure && res.issues.size == 2)
    }

    @Test
    fun `aetherrpg grid codec validates shape stars and synergies`() {
        val valid = ItemDataNode.fromAny(
            mapOf(
                "shape" to listOf("1", "1", "1"),
                "stars" to listOf("-1,0", "1,0"),
                "sets" to mapOf("steel" to 2),
                "synergies" to listOf(mapOf("tag" to "gem", "stats" to listOf("crit_chance +0.08"))),
            ),
        ) as ItemDataNode.Compound
        assertTrue(
            BuiltinComponentCodecs.AETHER_RPG_GRID.decode(
                ComponentDecodeContext("aetherrpg:grid", "iron_shortsword", valid, "test"),
            ) is ComponentDecodeResult.Success,
        )

        val invalid = ItemDataNode.fromAny(
            mapOf("shape" to listOf("00"), "stars" to listOf("bad")),
        ) as ItemDataNode.Compound
        assertTrue(
            BuiltinComponentCodecs.AETHER_RPG_GRID.decode(
                ComponentDecodeContext("aetherrpg:grid", "bad", invalid, "test"),
            ) is ComponentDecodeResult.Failure,
        )
    }

    @Test
    fun `aetherrpg wand codec validates slots and shuffle`() {
        val valid = ItemDataNode.fromAny(
            mapOf("slots" to 4, "mana_max" to 120.0, "mana_regen" to 12.0, "cast_delay_ms" to 250, "shuffle" to false),
        ) as ItemDataNode.Compound
        assertTrue(
            BuiltinComponentCodecs.AETHER_RPG_WAND.decode(
                ComponentDecodeContext("aetherrpg:wand", "oak_wand", valid, "test"),
            ) is ComponentDecodeResult.Success,
        )

        val invalid = ItemDataNode.fromAny(
            mapOf("slots" to 99, "mana_max" to 0),
        ) as ItemDataNode.Compound
        assertTrue(
            BuiltinComponentCodecs.AETHER_RPG_WAND.decode(
                ComponentDecodeContext("aetherrpg:wand", "bad_wand", invalid, "test"),
            ) is ComponentDecodeResult.Failure,
        )
    }
}
