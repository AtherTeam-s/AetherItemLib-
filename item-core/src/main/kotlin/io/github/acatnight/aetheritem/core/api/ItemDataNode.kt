package io.github.acatnight.aetheritem.core.api

/**
 * Immutable data node tree decoupled from Bukkit/YAML runtime types.
 * Inspired by 17Artist/Overture's ItemDataNode design.
 */
sealed interface ItemDataNode {
    data object Null : ItemDataNode
    data class Bool(val value: Boolean) : ItemDataNode
    data class Num(val value: Double) : ItemDataNode
    data class Str(val value: String) : ItemDataNode
    data class ListNode(val items: List<ItemDataNode>) : ItemDataNode
    data class Compound(val entries: Map<String, ItemDataNode>) : ItemDataNode {
        fun getString(key: String, default: String = ""): String =
            (entries[key] as? Str)?.value ?: default

        fun getDouble(key: String, default: Double = 0.0): Double =
            (entries[key] as? Num)?.value ?: default

        fun getInt(key: String, default: Int = 0): Int =
            getDouble(key, default.toDouble()).toInt()

        fun getBoolean(key: String, default: Boolean = false): Boolean =
            (entries[key] as? Bool)?.value ?: default

        fun getCompound(key: String): Compound? = entries[key] as? Compound

        fun getStringList(key: String): List<String> =
            (entries[key] as? ListNode)?.items?.mapNotNull { (it as? Str)?.value } ?: emptyList()

        fun deepMerge(override: Compound, unionListKeys: Set<String> = setOf("tags")): Compound {
            val out = LinkedHashMap<String, ItemDataNode>(entries)
            for ((k, v) in override.entries) {
                val baseVal = out[k]
                out[k] = when {
                    baseVal is Compound && v is Compound -> baseVal.deepMerge(v, unionListKeys)
                    k in unionListKeys && baseVal is ListNode && v is ListNode -> {
                        val merged = LinkedHashSet<ItemDataNode>()
                        merged.addAll(baseVal.items)
                        merged.addAll(v.items)
                        ListNode(merged.toList())
                    }
                    else -> v
                }
            }
            return Compound(out)
        }
    }

    companion object {
        fun fromAny(raw: Any?): ItemDataNode = when (raw) {
            null -> Null
            is ItemDataNode -> raw
            is Boolean -> Bool(raw)
            is Number -> Num(raw.toDouble())
            is String -> Str(raw)
            is List<*> -> ListNode(raw.map { fromAny(it) })
            is Map<*, *> -> Compound(
                raw.entries
                    .filter { it.key != null }
                    .associate { it.key.toString() to fromAny(it.value) },
            )
            else -> Str(raw.toString())
        }
    }
}
