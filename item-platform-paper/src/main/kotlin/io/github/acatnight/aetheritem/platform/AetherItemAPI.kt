package io.github.acatnight.aetheritem.platform

import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.core.api.*
import io.github.acatnight.aetheritem.core.config.DisplayTemplateRenderer
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerItemHeldEvent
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
        if (!ItemLibraryManager.autoRebuildOnHold) return
        val item = e.player.inventory.getItem(e.newSlot) ?: return
        if (item.type.isAir) return
        ItemLibraryManager.rebuildDisplay(item, player = e.player, force = false)
    }

    override fun onDisable() {
        Bukkit.getServicesManager().unregister(AetherItemAPI::class.java, AetherItemAPI)
    }
}
