package io.github.acatnight.aetheritem.platform

import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.core.api.*
import io.github.acatnight.aetheritem.core.binding.BindType
import io.github.acatnight.aetheritem.core.config.DisplayTemplateRenderer
import io.github.acatnight.aetheritem.core.script.ItemScriptTrigger
import org.bukkit.Bukkit
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.block.Action
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemConsumeEvent
import org.bukkit.event.player.PlayerItemHeldEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.ServicePriority
import taboolib.common.LifeCycle
import taboolib.common.platform.Awake
import taboolib.common.platform.Plugin
import taboolib.common.platform.event.SubscribeEvent
import taboolib.common.platform.function.info
import taboolib.platform.BukkitPlugin
import java.util.concurrent.ConcurrentHashMap

/**
 * Public facade for AetherItemLib (inspired by 17Artist/Overture's OvertureAPI).
 * Registered into Bukkit ServicesManager so AetherEngine, AetherRPG, and third-party plugins
 * can share a single standardized item library.
 */
object AetherItemAPI {

    private val componentCodecs = ConcurrentHashMap<String, ItemComponentCodec>()
    private val renderEntries = ConcurrentHashMap<String, RenderEntryRenderer>()

    @JvmStatic
    fun getItemIds(): List<String> = ItemLibraryManager.allItemIds().sorted()

    @JvmStatic
    @JvmOverloads
    fun generateItem(id: String, rarity: ItemRarity = ItemRarity.COMMON, player: Player? = null): ItemStack? =
        ItemLibraryManager.generateItem(id, rarity, player)

    @JvmStatic
    fun getDefinition(id: String): ItemDataNode.Compound? = ItemLibraryManager.getDefinition(id)

    @JvmStatic
    fun getComponent(itemId: String, componentKey: String): ItemDataNode.Compound? =
        ItemLibraryManager.getDefinition(itemId)?.getCompound("components")?.getCompound(componentKey)

    @JvmStatic
    fun getComponentJson(itemId: String, componentKey: String): String? {
        val comp = getComponent(itemId, componentKey) ?: return null
        return ItemLibraryManager.toJson(comp)
    }

    @JvmStatic
    fun isAetherItem(item: ItemStack?): Boolean = ItemLibraryManager.getItemId(item) != null

    @JvmStatic
    fun getItemId(item: ItemStack?): String? = ItemLibraryManager.getItemId(item)

    @JvmStatic
    fun isTradable(item: ItemStack?): Boolean = ItemLibraryManager.isTradable(item)

    @JvmStatic
    @JvmOverloads
    fun rebuildDisplay(item: ItemStack, player: Player? = null, force: Boolean = false): Boolean =
        ItemLibraryManager.rebuildDisplay(item, player, force)

    @JvmStatic
    @JvmOverloads
    fun rerollAffixes(item: ItemStack, rarityOverride: String? = null, player: Player? = null): Boolean =
        ItemLibraryManager.rerollAffixes(
            item = item,
            rarityOverride = rarityOverride?.takeIf { it.isNotBlank() }?.let(ItemRarity::parse),
            player = player,
        )

    @JvmStatic
    fun getLootTableIds(): List<String> = ItemLibraryManager.allLootTableIds().sorted()

    @JvmStatic
    @JvmOverloads
    fun rollLoot(tableId: String, player: Player? = null): List<ItemStack> =
        ItemLibraryManager.rollLoot(tableId, player)

    @JvmStatic
    fun serialize(item: ItemStack): String = ItemSerializer.serialize(item)

    @JvmStatic
    fun deserialize(base64: String?): ItemStack? = ItemSerializer.deserialize(base64)

    @JvmStatic
    fun reload(): ReloadReport = ItemLibraryManager.reloadAll()

    @JvmStatic
    fun registerComponentCodec(key: String, codec: ItemComponentCodec): RegistrationHandle {
        componentCodecs[key] = codec
        return RegistrationHandle { componentCodecs.remove(key, codec) }
    }

    @JvmStatic
    fun registerRenderEntry(key: String, renderer: RenderEntryRenderer): RegistrationHandle {
        renderEntries[key] = renderer
        return RegistrationHandle { renderEntries.remove(key, renderer) }
    }

    internal fun getCodec(key: String): ItemComponentCodec? = componentCodecs[key]
    internal fun allRenderEntries(): Map<String, RenderEntryRenderer> = renderEntries
}

object AetherItemBootstrap : Plugin() {

    override fun onEnable() {
        registerDefaultCodecs()
        registerDefaultRenderEntries()
        val report = ItemLibraryManager.reloadAll()
        Bukkit.getServicesManager().register(
            AetherItemAPI::class.java,
            AetherItemAPI,
            BukkitPlugin.getInstance(),
            ServicePriority.Normal,
        )
        info("[AetherItemLib] Enabled: ${report.itemsLoaded} items, ${report.displaysLoaded} displays, ${report.affixesLoaded} affixes, ${BuiltinComponentCodecs.all().size} codecs (${report.issues.size} issues, ${report.durationMs}ms).")
    }

    private fun registerDefaultCodecs() {
        BuiltinComponentCodecs.all().forEach { (key, codec) ->
            AetherItemAPI.registerComponentCodec(key, codec)
        }
    }

    private fun registerDefaultRenderEntries() {
        AetherItemAPI.registerRenderEntry("aetheritem:binding") { ctx ->
            val raw = ctx.definition.getCompound("components")?.getCompound("aetheritem:binding")?.getString("type")
            when (BindType.parse(raw)) {
                BindType.PICKUP -> listOf("§c拾取绑定")
                BindType.EQUIP -> listOf("§e装备后绑定")
                BindType.ACCOUNT -> listOf("§b账号绑定")
                BindType.SOULBOUND -> listOf("§4灵魂绑定")
                BindType.NONE -> emptyList()
            }
        }
        AetherItemAPI.registerRenderEntry("aetherattr:stats") { ctx ->
            val stats = ctx.definition.getCompound("components")?.getCompound("aetherattr:stats") ?: return@registerRenderEntry emptyList()
            if (stats.entries.isEmpty()) return@registerRenderEntry emptyList()
            val lines = mutableListOf("§7— 主属性 —")
            for ((statKey, node) in stats.entries) {
                val valStr = when (node) {
                    is ItemDataNode.Num -> {
                        val v = node.value
                        val num = if (v == v.toLong().toDouble()) "${v.toLong()}" else "$v"
                        if (v >= 0) "+$num" else num
                    }
                    is ItemDataNode.Str -> node.value
                    else -> continue
                }
                lines += "§a  • $statKey $valStr"
            }
            lines
        }
        AetherItemAPI.registerRenderEntry("aetherrpg:wand_summary") { ctx ->
            val wand = ctx.definition.getCompound("components")?.getCompound("aetherrpg:wand") ?: return@registerRenderEntry emptyList()
            val slots = wand.getInt("slots", 0)
            val manaMax = wand.getInt("mana_max", 0)
            val manaRegen = wand.getInt("mana_regen", 0)
            val delayMs = wand.getInt("cast_delay_ms", 0)
            val mode = if (wand.getBoolean("shuffle", false)) "§c乱序" else "§a有序"
            listOf(
                "§d— 法杖参数 —",
                "§7  法术槽位: §f$slots §8| §7模式: $mode",
                "§7  法力上限: §b$manaMax §8| §7回蓝: §b+$manaRegen/s",
                "§7  施法延迟: §e${delayMs}ms",
            )
        }
        AetherItemAPI.registerRenderEntry("aetheritem:affixes") { ctx ->
            @Suppress("UNCHECKED_CAST")
            val lines = ctx.instanceData["affixesFormatted"] as? List<String> ?: emptyList()
            if (lines.isEmpty()) emptyList()
            else listOf("§7— 随机副词条 —") + lines.map { "§b  ✦ $it" }
        }
        AetherItemAPI.registerRenderEntry("aetheritem:tags") { ctx ->
            val tags = ctx.definition.getStringList("tags")
            if (tags.isEmpty()) emptyList()
            else listOf("§8标签: ${tags.joinToString(", ")}")
        }
        AetherItemAPI.registerRenderEntry("aetherrpg:grid_summary") { ctx ->
            val grid = ctx.definition.getCompound("components")?.getCompound("aetherrpg:grid") ?: return@registerRenderEntry emptyList()
            val lines = mutableListOf<String>()
            val shape = grid.getStringList("shape")
            if (shape.isNotEmpty()) {
                val cellCount = shape.sumOf { r -> r.count { it == '1' || it == '#' } }
                lines += "§7格子占用: §e${cellCount}格"
            }
            val stars = grid.getStringList("stars")
            if (stars.isNotEmpty()) {
                lines += "§e★ 协同槽: §f${stars.size}"
            }
            val sets = grid.getCompound("sets")
            if (sets != null && sets.entries.isNotEmpty()) {
                val text = sets.entries.entries.joinToString(" ") { (k, v) -> "§6$k§f+${(v as? ItemDataNode.Num)?.value?.toInt() ?: 0}" }
                lines += "§d套装点数: $text"
            }
            lines
        }
    }

    @SubscribeEvent
    fun onItemHeld(e: PlayerItemHeldEvent) {
        val item = e.player.inventory.getItem(e.newSlot) ?: return
        if (item.type.isAir) return
        if (ItemLibraryManager.autoRebuildOnHold) {
            ItemLibraryManager.rebuildDisplay(item, player = e.player, force = false)
        }
        ItemScriptRunner.trigger(ItemScriptTrigger.ON_HOLD, e.player, item)
    }

    @SubscribeEvent
    fun onInteract(e: PlayerInteractEvent) {
        if (e.hand != EquipmentSlot.HAND) return
        val item = e.item ?: return
        if (item.type.isAir) return
        val trigger = when (e.action) {
            Action.RIGHT_CLICK_AIR, Action.RIGHT_CLICK_BLOCK -> ItemScriptTrigger.ON_RIGHT_CLICK
            Action.LEFT_CLICK_AIR, Action.LEFT_CLICK_BLOCK -> ItemScriptTrigger.ON_LEFT_CLICK
            else -> return
        }
        if (ItemScriptRunner.trigger(trigger, e.player, item)) {
            e.isCancelled = true
        }
    }

    @SubscribeEvent
    fun onHit(e: EntityDamageByEntityEvent) {
        val attacker = e.damager as? Player ?: return
        val target = e.entity as? LivingEntity ?: return
        val hand = attacker.inventory.itemInMainHand
        if (hand.type.isAir) return
        if (ItemScriptRunner.trigger(ItemScriptTrigger.ON_HIT, attacker, hand, target)) {
            e.isCancelled = true
        }
    }

    @SubscribeEvent
    fun onKill(e: EntityDeathEvent) {
        val killer = e.entity.killer ?: return
        val hand = killer.inventory.itemInMainHand
        if (hand.type.isAir) return
        ItemScriptRunner.trigger(ItemScriptTrigger.ON_KILL, killer, hand, e.entity)
    }

    @SubscribeEvent
    fun onConsume(e: PlayerItemConsumeEvent) {
        if (ItemScriptRunner.trigger(ItemScriptTrigger.ON_CONSUME, e.player, e.item)) {
            e.isCancelled = true
        }
    }

    @SubscribeEvent
    fun onQuit(e: PlayerQuitEvent) {
        ItemScriptRunner.clearPlayer(e.player.uniqueId)
    }

    override fun onDisable() {
        Bukkit.getServicesManager().unregister(AetherItemAPI::class.java, AetherItemAPI)
    }
}
