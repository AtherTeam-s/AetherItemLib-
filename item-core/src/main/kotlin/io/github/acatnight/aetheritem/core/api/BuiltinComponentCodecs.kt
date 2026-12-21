package io.github.acatnight.aetheritem.core.api

/**
 * Built-in component codecs validating namespaced blocks owned by AetherEngine and AetherRPG:
 * - `aether:visual`: custom model path, held-item scale, weapon trail color, CustomModelData.
 * - `aetherrpg:grid`: Backpack Battles shape matrix, star offsets, set points, stat lines, synergies.
 * - `aetherrpg:wand`: Noita-style wand socket count, mana pool/regen, cast delay, shuffle default.
 */
object BuiltinComponentCodecs {

    private val HEX_COLOR_REGEX = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
    private val OFFSET_PAIR_REGEX = Regex("^-?\\d+,-?\\d+$")

    val AETHER_VISUAL: ItemComponentCodec = object : ItemComponentCodec {
        override val schemaVersion: Int = 1

        override fun decode(context: ComponentDecodeContext): ComponentDecodeResult {
            val issues = mutableListOf<ComponentIssue>()
            val src = context.source

            if (src.entries.containsKey("scale")) {
                val scale = (src.entries["scale"] as? ItemDataNode.Num)?.value
                if (scale == null || scale <= 0.0 || scale > 16.0) {
                    issues += ComponentIssue("scale", "must be a number in (0, 16]")
                }
            }
            if (src.entries.containsKey("trail_color")) {
                val color = (src.entries["trail_color"] as? ItemDataNode.Str)?.value
                if (color == null || !HEX_COLOR_REGEX.matches(color)) {
                    issues += ComponentIssue("trail_color", "must be a hex color like #FFE066 or #AAFFE066")
                }
            }
            if (src.entries.containsKey("custom_model_data")) {
                val cmd = (src.entries["custom_model_data"] as? ItemDataNode.Num)?.value
                if (cmd == null || cmd < 0.0 || cmd != cmd.toInt().toDouble()) {
                    issues += ComponentIssue("custom_model_data", "must be a non-negative integer")
                }
            }
            if (src.entries.containsKey("model")) {
                val model = (src.entries["model"] as? ItemDataNode.Str)?.value
                if (model.isNullOrBlank()) {
                    issues += ComponentIssue("model", "must be a non-blank model path/id")
                }
            }

            return if (issues.isEmpty()) ComponentDecodeResult.Success(src) else ComponentDecodeResult.Failure(issues)
        }
    }

    val AETHER_RPG_GRID: ItemComponentCodec = object : ItemComponentCodec {
        override val schemaVersion: Int = 1

        override fun decode(context: ComponentDecodeContext): ComponentDecodeResult {
            val issues = mutableListOf<ComponentIssue>()
            val src = context.source

            val shape = src.getStringList("shape")
            if (shape.isEmpty()) {
                issues += ComponentIssue("shape", "must be a non-empty list of row strings (e.g. [\"1\", \"1\"])")
            } else {
                val hasCell = shape.any { row -> row.any { it == '1' || it == '#' } }
                if (!hasCell) {
                    issues += ComponentIssue("shape", "must contain at least one occupied cell ('1' or '#')")
                }
                val invalidRow = shape.indexOfFirst { row -> row.any { it !in charArrayOf('0', '1', '.', '#') } }
                if (invalidRow >= 0) {
                    issues += ComponentIssue("shape[$invalidRow]", "contains invalid character; allowed: 0, 1, ., #")
                }
            }

            val stars = src.getStringList("stars")
            stars.forEachIndexed { idx, raw ->
                if (!OFFSET_PAIR_REGEX.matches(raw.trim())) {
                    issues += ComponentIssue("stars[$idx]", "must match 'x,y' integer offset (got '$raw')")
                }
            }

            val sets = src.getCompound("sets")
            if (sets != null) {
                for ((setId, node) in sets.entries) {
                    val v = (node as? ItemDataNode.Num)?.value
                    if (v == null || v <= 0.0 || v != v.toInt().toDouble()) {
                        issues += ComponentIssue("sets.$setId", "must be a positive integer")
                    }
                }
            }

            val synergies = (src.entries["synergies"] as? ItemDataNode.ListNode)?.items
            synergies?.forEachIndexed { idx, node ->
                val obj = node as? ItemDataNode.Compound
                if (obj == null || obj.getString("tag").isBlank()) {
                    issues += ComponentIssue("synergies[$idx].tag", "must specify a non-blank tag")
                }
            }

            return if (issues.isEmpty()) ComponentDecodeResult.Success(src) else ComponentDecodeResult.Failure(issues)
        }
    }

    val AETHER_RPG_WAND: ItemComponentCodec = object : ItemComponentCodec {
        override val schemaVersion: Int = 1

        override fun decode(context: ComponentDecodeContext): ComponentDecodeResult {
            val issues = mutableListOf<ComponentIssue>()
            val src = context.source

            val slots = (src.entries["slots"] as? ItemDataNode.Num)?.value
            if (slots == null || slots < 1.0 || slots > 12.0 || slots != slots.toInt().toDouble()) {
                issues += ComponentIssue("slots", "must be an integer in [1, 12]")
            }
            if (src.entries.containsKey("mana_max")) {
                val max = (src.entries["mana_max"] as? ItemDataNode.Num)?.value
                if (max == null || max <= 0.0) {
                    issues += ComponentIssue("mana_max", "must be > 0")
                }
            }
            if (src.entries.containsKey("mana_regen")) {
                val regen = (src.entries["mana_regen"] as? ItemDataNode.Num)?.value
                if (regen == null || regen < 0.0) {
                    issues += ComponentIssue("mana_regen", "must be >= 0")
                }
            }
            if (src.entries.containsKey("cast_delay_ms")) {
                val delay = (src.entries["cast_delay_ms"] as? ItemDataNode.Num)?.value
                if (delay == null || delay < 0.0) {
                    issues += ComponentIssue("cast_delay_ms", "must be >= 0")
                }
            }
            if (src.entries.containsKey("shuffle") && src.entries["shuffle"] !is ItemDataNode.Bool) {
                issues += ComponentIssue("shuffle", "must be a boolean")
            }

            return if (issues.isEmpty()) ComponentDecodeResult.Success(src) else ComponentDecodeResult.Failure(issues)
        }
    }

    val AETHER_ITEM_BINDING: ItemComponentCodec = object : ItemComponentCodec {
        override val schemaVersion: Int = 1

        override fun decode(context: ComponentDecodeContext): ComponentDecodeResult {
            val typeRaw = context.source.getString("type", "NONE").uppercase()
            val allowed = setOf("NONE", "PICKUP", "EQUIP", "ACCOUNT", "SOULBOUND", "BOP", "BOE", "BOA")
            return if (typeRaw in allowed) {
                ComponentDecodeResult.Success(context.source)
            } else {
                ComponentDecodeResult.Failure(listOf(ComponentIssue("type", "invalid bind type '$typeRaw'")))
            }
        }
    }

    val AETHER_ATTR_STATS: ItemComponentCodec = object : ItemComponentCodec {
        override val schemaVersion: Int = 1

        override fun decode(context: ComponentDecodeContext): ComponentDecodeResult {
            val issues = mutableListOf<ComponentIssue>()
            for ((statId, node) in context.source.entries) {
                if (node !is ItemDataNode.Num && node !is ItemDataNode.Str) {
                    issues += ComponentIssue(statId, "must be a numeric value or stat expression string")
                }
            }
            return if (issues.isEmpty()) ComponentDecodeResult.Success(context.source) else ComponentDecodeResult.Failure(issues)
        }
    }

    val AETHER_ITEM_SCRIPTS: ItemComponentCodec = object : ItemComponentCodec {
        override val schemaVersion: Int = 1

        private val allowedTriggers = setOf(
            "on_right_click",
            "on_left_click",
            "on_hit",
            "on_kill",
            "on_equip",
            "on_unequip",
            "on_hold",
            "on_consume",
        )

        override fun decode(context: ComponentDecodeContext): ComponentDecodeResult {
            val issues = mutableListOf<ComponentIssue>()
            for ((trigger, node) in context.source.entries) {
                if (trigger !in allowedTriggers) {
                    issues += ComponentIssue(trigger, "unknown script trigger '$trigger'")
                    continue
                }
                val obj = node as? ItemDataNode.Compound
                if (obj == null) {
                    issues += ComponentIssue(trigger, "must be a mapping with 'script'")
                    continue
                }
                if (obj.getString("script").isBlank()) {
                    issues += ComponentIssue("$trigger.script", "must be a non-blank script path")
                }
                if (obj.entries.containsKey("cooldown_ms")) {
                    val cd = (obj.entries["cooldown_ms"] as? ItemDataNode.Num)?.value
                    if (cd == null || cd < 0.0) {
                        issues += ComponentIssue("$trigger.cooldown_ms", "must be >= 0")
                    }
                }
                if (obj.entries.containsKey("chance")) {
                    val ch = (obj.entries["chance"] as? ItemDataNode.Num)?.value
                    if (ch == null || ch < 0.0 || ch > 1.0) {
                        issues += ComponentIssue("$trigger.chance", "must be in [0.0, 1.0]")
                    }
                }
                if (obj.entries.containsKey("cancel_event") && obj.entries["cancel_event"] !is ItemDataNode.Bool) {
                    issues += ComponentIssue("$trigger.cancel_event", "must be a boolean")
                }
            }
            return if (issues.isEmpty()) ComponentDecodeResult.Success(context.source) else ComponentDecodeResult.Failure(issues)
        }
    }

    val AETHER_ENGINE_COSMETIC: ItemComponentCodec = object : ItemComponentCodec {
        override val schemaVersion: Int = 1

        private val allowedModes = setOf("EQUIP_SLOT", "UNLOCK_CONSUME")

        override fun decode(context: ComponentDecodeContext): ComponentDecodeResult {
            val issues = mutableListOf<ComponentIssue>()
            val src = context.source
            if (src.getString("id").isBlank()) {
                issues += ComponentIssue("id", "must specify a non-blank AetherEngine cosmetic id")
            }
            val mode = src.getString("mode", "EQUIP_SLOT").uppercase()
            if (mode !in allowedModes) {
                issues += ComponentIssue("mode", "must be EQUIP_SLOT or UNLOCK_CONSUME (got '$mode')")
            }
            if (src.entries.containsKey("dyeable") && src.entries["dyeable"] !is ItemDataNode.Bool) {
                issues += ComponentIssue("dyeable", "must be a boolean")
            }
            if (src.entries.containsKey("duration_ms")) {
                val dur = (src.entries["duration_ms"] as? ItemDataNode.Num)?.value
                if (dur == null || dur <= 0.0) {
                    issues += ComponentIssue("duration_ms", "must be > 0")
                }
            }
            return if (issues.isEmpty()) ComponentDecodeResult.Success(src) else ComponentDecodeResult.Failure(issues)
        }
    }

    fun all(): Map<String, ItemComponentCodec> = mapOf(
        "aether:visual" to AETHER_VISUAL,
        "aetherrpg:grid" to AETHER_RPG_GRID,
        "aetherrpg:wand" to AETHER_RPG_WAND,
        "aetheritem:binding" to AETHER_ITEM_BINDING,
        "aetherattr:stats" to AETHER_ATTR_STATS,
        "aetheritem:scripts" to AETHER_ITEM_SCRIPTS,
        "aetherengine:cosmetic" to AETHER_ENGINE_COSMETIC,
    )
}
