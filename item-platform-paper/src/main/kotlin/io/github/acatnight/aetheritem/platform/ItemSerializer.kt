package io.github.acatnight.aetheritem.platform

import org.bukkit.inventory.ItemStack
import java.util.Base64

/**
 * Lossless binary/Base64 ItemStack serializer backed by Paper's native DataComponents bytes API.
 * Preserves all AetherItemLib PDC data, rarity, affixes, enchants, and custom model components
 * for database escrow in AetherMarket (Auction House & Market).
 */
object ItemSerializer {

    /**
     * Serializes a Bukkit/Paper [ItemStack] into a Base64-encoded binary payload.
     */
    @JvmStatic
    fun serialize(item: ItemStack): String {
        val bytes = item.serializeAsBytes()
        return Base64.getEncoder().encodeToString(bytes)
    }

    /**
     * Deserializes a Base64 payload produced by [serialize] back into an [ItemStack].
     * Returns null when the input is blank, malformed, or cannot be decoded.
     */
    @JvmStatic
    fun deserialize(base64: String?): ItemStack? {
        if (base64.isNullOrBlank()) return null
        return try {
            val bytes = Base64.getDecoder().decode(base64)
            ItemStack.deserializeBytes(bytes)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
