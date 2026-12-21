package io.github.acatnight.aetheritem.core.script

import io.github.acatnight.aetheritem.core.api.ItemDataNode

enum class ItemScriptTrigger(val key: String) {
    ON_RIGHT_CLICK("on_right_click"),
    ON_LEFT_CLICK("on_left_click"),
    ON_HIT("on_hit"),
    ON_KILL("on_kill"),
    ON_EQUIP("on_equip"),
    ON_UNEQUIP("on_unequip"),
    ON_HOLD("on_hold"),
    ON_CONSUME("on_consume");

    companion object {
        fun fromKey(key: String): ItemScriptTrigger? =
            entries.firstOrNull { it.key.equals(key.trim(), ignoreCase = true) }
    }
}

data class ItemScriptBinding(
    val trigger: ItemScriptTrigger,
    val scriptPath: String,
    val cooldownMs: Long = 0L,
    val chance: Double = 1.0,
    val cancelEvent: Boolean = false,
    val args: Map<String, Any?> = emptyMap(),
)

object ItemScriptParser {
    fun parse(definition: ItemDataNode.Compound): Map<ItemScriptTrigger, ItemScriptBinding> {
        val scriptsNode = definition.getCompound("components")?.getCompound("aetheritem:scripts")
            ?: return emptyMap()
        val out = linkedMapOf<ItemScriptTrigger, ItemScriptBinding>()
        for ((key, value) in scriptsNode.entries) {
            val trigger = ItemScriptTrigger.fromKey(key) ?: continue
            val obj = value as? ItemDataNode.Compound ?: continue
            val path = obj.getString("script").trim()
            if (path.isEmpty()) continue
            val cooldownMs = obj.getDouble("cooldown_ms", 0.0).toLong().coerceAtLeast(0L)
            val chance = obj.getDouble("chance", 1.0).coerceIn(0.0, 1.0)
            val cancelEvent = obj.getBoolean("cancel_event", false)
            val args = unwrapCompound(obj.getCompound("args"))
            out[trigger] = ItemScriptBinding(
                trigger = trigger,
                scriptPath = path,
                cooldownMs = cooldownMs,
                chance = chance,
                cancelEvent = cancelEvent,
                args = args,
            )
        }
        return out
    }

    private fun unwrapCompound(node: ItemDataNode.Compound?): Map<String, Any?> =
        node?.entries?.mapValues { unwrap(it.value) } ?: emptyMap()

    private fun unwrap(node: ItemDataNode): Any? = when (node) {
        ItemDataNode.Null -> null
        is ItemDataNode.Bool -> node.value
        is ItemDataNode.Num -> if (node.value == node.value.toLong().toDouble()) node.value.toLong() else node.value
        is ItemDataNode.Str -> node.value
        is ItemDataNode.ListNode -> node.items.map { unwrap(it) }
        is ItemDataNode.Compound -> node.entries.mapValues { unwrap(it.value) }
    }
}
