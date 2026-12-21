package io.github.acatnight.aetheritem.platform.gui

import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.platform.ItemGroupInfo
import io.github.acatnight.aetheritem.platform.ItemLibraryManager
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import taboolib.common.platform.event.SubscribeEvent
import taboolib.module.chat.colored
import kotlin.math.max
import kotlin.math.min

/**
 * 2-level categorized GUI Warehouse for AetherItemLib:
 *  - Level 1: Group overview (auto-discovered from `items/<group>/` folders & `__group__.yml`) + All Items shortcut.
 *  - Level 2: Paginated item browser per group with 1-click grab (x1 / x16 / random rarity) and live rarity switcher.
 */
object ItemWarehouseGui {

    private const val PAGE_SIZE = 45
    private const val ALL_GROUP_KEY = "__all__"

    private class WarehouseHolder(
        val groupKey: String?, // null = Group Overview, "__all__" = All Items, else group key
        val page: Int,
        val rarity: ItemRarity,
        val slotToTarget: Map<Int, String>,
    ) : InventoryHolder {
        lateinit var backingInventory: Inventory
        override fun getInventory(): Inventory = backingInventory
    }

    fun openOverview(player: Player, page: Int = 0, rarity: ItemRarity = ItemRarity.COMMON) {
        val groups = ItemLibraryManager.allGroups()
        val totalPages = max(1, (groups.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val safePage = page.coerceIn(0, totalPages - 1)
        val start = safePage * PAGE_SIZE
        val slice = groups.drop(start).take(PAGE_SIZE)

        val slotMap = linkedMapOf<Int, String>()
        val holder = WarehouseHolder(null, safePage, rarity, slotMap)
        val inv = Bukkit.createInventory(
            holder,
            54,
            "§8[物品库] §6分组仓库 §7(${safePage + 1}/$totalPages)".colored(),
        )
        holder.backingInventory = inv

        slice.forEachIndexed { idx, g ->
            inv.setItem(idx, buildGroupIcon(g))
            slotMap[idx] = g.key
        }

        fillBottomBar(inv)
        inv.setItem(
            45,
            makeButton(
                Material.ENDER_CHEST,
                "§b全部物品 §7(${ItemLibraryManager.allItemIds().size})",
                listOf("§7无视分组浏览所有已加载物品", "§e点击查看全部"),
            ),
        )
        if (safePage > 0) inv.setItem(48, makeButton(Material.ARROW, "§e上一页", listOf("§7跳转到第 $safePage 页")))
        inv.setItem(49, buildRarityButton(rarity))
        if (safePage + 1 < totalPages) inv.setItem(50, makeButton(Material.ARROW, "§e下一页", listOf("§7跳转到第 ${safePage + 2} 页")))
        inv.setItem(52, makeButton(Material.REPEATER, "§a重载物品库", listOf("§7热重载 items/ 目录并刷新当前仓库")))
        inv.setItem(53, makeButton(Material.BARRIER, "§c关闭仓库", listOf("§7点击关闭")))

        player.openInventory(inv)
    }

    fun openGroup(player: Player, groupKey: String, page: Int = 0, rarity: ItemRarity = ItemRarity.COMMON) {
        val (titleLabel, itemIds) = if (groupKey == ALL_GROUP_KEY) {
            "全部物品" to ItemLibraryManager.allItemIds().sorted()
        } else {
            val g = ItemLibraryManager.getGroup(groupKey)
            if (g == null) {
                openOverview(player, 0, rarity)
                return
            }
            g.displayName to g.itemIds
        }

        val totalPages = max(1, (itemIds.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val safePage = page.coerceIn(0, totalPages - 1)
        val slice = itemIds.drop(safePage * PAGE_SIZE).take(PAGE_SIZE)

        val slotMap = linkedMapOf<Int, String>()
        val holder = WarehouseHolder(groupKey, safePage, rarity, slotMap)
        val inv = Bukkit.createInventory(
            holder,
            54,
            "§8[物品库] §6$titleLabel §7(${safePage + 1}/$totalPages)".colored(),
        )
        holder.backingInventory = inv

        slice.forEachIndexed { idx, itemId ->
            val preview = ItemLibraryManager.generateItem(itemId, rarity, player) ?: makeButton(
                Material.BARRIER,
                "§c$itemId",
                listOf("§7无法生成预览"),
            )
            appendWarehouseHint(preview, itemId, rarity)
            inv.setItem(idx, preview)
            slotMap[idx] = itemId
        }

        fillBottomBar(inv)
        inv.setItem(45, makeButton(Material.BOOK, "§e返回分组列表", listOf("§7回到物品库分组总览")))
        if (safePage > 0) inv.setItem(48, makeButton(Material.ARROW, "§e上一页", listOf("§7跳转到第 $safePage 页")))
        inv.setItem(49, buildRarityButton(rarity))
        if (safePage + 1 < totalPages) inv.setItem(50, makeButton(Material.ARROW, "§e下一页", listOf("§7跳转到第 ${safePage + 2} 页")))
        inv.setItem(53, makeButton(Material.BARRIER, "§c关闭仓库", listOf("§7点击关闭")))

        player.openInventory(inv)
    }

    @SubscribeEvent
    fun onClick(event: InventoryClickEvent) {
        val holder = event.inventory.holder as? WarehouseHolder ?: return
        event.isCancelled = true
        val player = event.whoClicked as? Player ?: return
        val rawSlot = event.rawSlot
        if (rawSlot < 0 || rawSlot >= 54) return

        // Content area (0..44)
        if (rawSlot < PAGE_SIZE) {
            val target = holder.slotToTarget[rawSlot] ?: return
            if (holder.groupKey == null) {
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.7f, 1.15f)
                openGroup(player, target, 0, holder.rarity)
            } else {
                val chosenRarity = if (event.isRightClick) {
                    ItemRarity.entries.random()
                } else {
                    holder.rarity
                }
                val amount = if (event.isShiftClick) 16 else 1
                var given = 0
                repeat(amount) {
                    val stack = ItemLibraryManager.generateItem(target, chosenRarity, player) ?: return@repeat
                    player.inventory.addItem(stack)
                    given++
                }
                if (given > 0) {
                    player.playSound(player.location, Sound.ENTITY_ITEM_PICKUP, 0.8f, 1.2f)
                    player.sendMessage(
                        "§a[AetherItemLib] §f已拿取 ${chosenRarity.colorCode}[${chosenRarity.displayName}] §e$target §7x$given",
                    )
                }
            }
            return
        }

        // Bottom toolbar (45..53)
        when (rawSlot) {
            45 -> {
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.7f, 1.0f)
                if (holder.groupKey == null) {
                    openGroup(player, ALL_GROUP_KEY, 0, holder.rarity)
                } else {
                    openOverview(player, 0, holder.rarity)
                }
            }
            48 -> if (holder.page > 0) {
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.7f, 1.0f)
                if (holder.groupKey == null) openOverview(player, holder.page - 1, holder.rarity)
                else openGroup(player, holder.groupKey, holder.page - 1, holder.rarity)
            }
            49 -> {
                val nextRarity = nextRarity(holder.rarity)
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.7f, 1.25f)
                if (holder.groupKey == null) openOverview(player, holder.page, nextRarity)
                else openGroup(player, holder.groupKey, holder.page, nextRarity)
            }
            50 -> {
                player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.7f, 1.0f)
                if (holder.groupKey == null) openOverview(player, holder.page + 1, holder.rarity)
                else openGroup(player, holder.groupKey, holder.page + 1, holder.rarity)
            }
            52 -> if (holder.groupKey == null) {
                val report = ItemLibraryManager.reloadAll()
                player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.4f)
                player.sendMessage("§a[AetherItemLib] 已重载 ${report.itemsLoaded} 个物品 / ${ItemLibraryManager.allGroups().size} 个分组。")
                openOverview(player, 0, holder.rarity)
            }
            53 -> player.closeInventory()
        }
    }

    private fun nextRarity(cur: ItemRarity): ItemRarity {
        val values = ItemRarity.entries
        return values[(cur.ordinal + 1) % values.size]
    }

    private fun buildGroupIcon(group: ItemGroupInfo): ItemStack {
        val previewNames = group.itemIds.take(4).joinToString("§7, §f")
        val more = if (group.itemIds.size > 4) " §8... 等 ${group.itemIds.size} 件" else ""
        return makeButton(
            group.iconMaterial,
            "§6§l${group.displayName} §7(${group.itemIds.size})",
            listOf(
                "§8目录: items/${group.key}/",
                "§7包含: §f$previewNames$more",
                "",
                "§e▸ 点击进入该分组拿取物品",
            ),
        )
    }

    private fun buildRarityButton(rarity: ItemRarity): ItemStack {
        val mat = when (rarity) {
            ItemRarity.COMMON -> Material.IRON_INGOT
            ItemRarity.RARE -> Material.LAPIS_LAZULI
            ItemRarity.EPIC -> Material.AMETHYST_SHARD
            ItemRarity.LEGENDARY -> Material.GOLD_INGOT
        }
        return makeButton(
            mat,
            "§7当前发放品质: ${rarity.colorCode}§l${rarity.displayName}",
            listOf(
                "§7左键点击物品时将按此品质生成词条",
                "§e▸ 点击切换下一个品质",
            ),
        )
    }

    private fun appendWarehouseHint(stack: ItemStack, itemId: String, rarity: ItemRarity) {
        val meta = stack.itemMeta ?: return
        val lore = meta.lore?.toMutableList() ?: mutableListOf()
        lore += "§8────────────────────"
        lore += "§8ID: §7$itemId"
        lore += "§a左键 §7拿取 x1 (${rarity.colorCode}${rarity.displayName}§7)"
        lore += "§eShift+左键 §7拿取 x16  §b右键 §7随机品质 x1"
        meta.lore = lore
        stack.itemMeta = meta
    }

    private fun fillBottomBar(inv: Inventory) {
        val filler = makeButton(Material.BLACK_STAINED_GLASS_PANE, " ", emptyList())
        for (slot in 45..53) inv.setItem(slot, filler)
    }

    private fun makeButton(material: Material, name: String, lore: List<String>): ItemStack {
        val stack = ItemStack(material, 1)
        val meta = stack.itemMeta ?: return stack
        meta.setDisplayName(name.colored())
        if (lore.isNotEmpty()) meta.lore = lore.map { it.colored() }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS)
        stack.itemMeta = meta
        return stack
    }
}
