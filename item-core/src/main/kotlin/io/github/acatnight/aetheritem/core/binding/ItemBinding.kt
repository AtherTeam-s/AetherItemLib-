package io.github.acatnight.aetheritem.core.binding

/**
 * Item binding policy enforced before trading in AetherMarket- or player drops.
 */
enum class BindType {
    NONE,
    PICKUP,
    EQUIP,
    ACCOUNT,
    SOULBOUND;

    companion object {
        fun parse(raw: String?): BindType = when (raw?.trim()?.uppercase()) {
            "PICKUP", "BOP" -> PICKUP
            "EQUIP", "BOE" -> EQUIP
            "ACCOUNT", "BOA" -> ACCOUNT
            "SOULBOUND" -> SOULBOUND
            else -> NONE
        }

        /**
         * Returns true if an item with [bindType] and optional [boundOwner] can be listed on AetherMarket-.
         */
        fun isTradable(bindType: BindType, boundOwner: String?): Boolean = when (bindType) {
            NONE -> true
            EQUIP -> boundOwner.isNullOrBlank()
            PICKUP, ACCOUNT, SOULBOUND -> false
        }
    }
}
