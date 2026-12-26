package io.github.acatnight.aetheritem.platform.command

import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.platform.AetherItemAPI
import io.github.acatnight.aetheritem.platform.ItemLibraryManager
import io.github.acatnight.aetheritem.platform.gui.ItemWarehouseGui
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import taboolib.common.platform.command.*
import taboolib.expansion.createHelper

import taboolib.common.platform.function.getDataFolder
import taboolib.module.configuration.Configuration
import java.io.File

@CommandHeader(
    name = "aetheritem",
    aliases = ["ai"],
    permission = "aetheritem.admin",
    description = "AetherItemLib main command",
)
object AetherItemCommand {

    private fun lang(key: String, fallback: String, vararg vars: Pair<String, Any>): String {
        val f = File(getDataFolder(), "lang/zh_CN.yml")
        if (!f.exists()) {
            f.parentFile?.mkdirs()
            f.writeText(
                """
                # ============================================================
                # AetherItemLib 中文语言包（支持 & 颜色代码与 {var} 占位符）
                # ============================================================

                cmd:
                  list: "&6[AetherItemLib] &7已加载物品 ({count}): &f{items}"
                  reload_ok: "&a[AetherItemLib] 重载成功: {items} 物品 / {displays} 模板 / {affixes} 副词条 ({ms}ms)"
                  reload_err: "&c[AetherItemLib] 重载存在 {errors} 处错误（已保留旧快照）："
                """.trimIndent() + "\n",
                Charsets.UTF_8,
            )
        }
        var text = runCatching { Configuration.loadFromFile(f).getString(key) }.getOrNull() ?: fallback
        for ((k, v) in vars) text = text.replace("{$k}", v.toString())
        return text.replace('&', '§')
    }

    @CommandBody
    val main = mainCommand {
        createHelper()
    }

    @CommandBody
    val gui = subCommand {
        execute<Player> { sender, _, _ ->
            ItemWarehouseGui.openOverview(sender)
        }
        dynamic("group") {
            suggestion<Player> { _, _ -> ItemLibraryManager.allGroups().map { it.key } }
            execute<Player> { sender, ctx, _ ->
                ItemWarehouseGui.openGroup(sender, ctx["group"])
            }
        }
    }

    @CommandBody
    val warehouse = subCommand {
        execute<Player> { sender, _, _ ->
            ItemWarehouseGui.openOverview(sender)
        }
    }

    @CommandBody
    val list = subCommand {
        execute<CommandSender> { sender, _, _ ->
            val ids = AetherItemAPI.getItemIds()
            sender.sendMessage(lang("cmd.list", "&6[AetherItemLib] &7已加载物品 ({count}): &f{items}", "count" to ids.size, "items" to ids.joinToString(", ")))
        }
    }

    @CommandBody
    val reload = subCommand {
        execute<CommandSender> { sender, _, _ ->
            val report = AetherItemAPI.reload()
            if (report.hasFatalErrors) {
                sender.sendMessage(lang("cmd.reload_err", "&c[AetherItemLib] 重载存在 {errors} 处错误（已保留旧快照）：", "errors" to report.issues.size))
                report.issues.take(8).forEach {
                    sender.sendMessage("§7  - §c${it.sourceFile}#${it.entryId}.${it.field}: ${it.message}")
                }
            } else {
                sender.sendMessage(lang("cmd.reload_ok", "&a[AetherItemLib] 重载成功: {items} 物品 / {displays} 模板 / {affixes} 副词条 ({ms}ms)", "items" to report.itemsLoaded, "displays" to report.displaysLoaded, "affixes" to report.affixesLoaded, "ms" to report.durationMs))
            }
        }
    }

    @CommandBody
    val give = subCommand {
        dynamic("player") {
            suggestion<CommandSender> { _, _ -> Bukkit.getOnlinePlayers().map { it.name } }
            dynamic("itemId") {
                suggestion<CommandSender> { _, _ -> AetherItemAPI.getItemIds() }
                execute<CommandSender> { sender, ctx, _ ->
                    giveItem(sender, ctx["player"], ctx["itemId"], "COMMON")
                }
                dynamic("rarity") {
                    suggestion<CommandSender> { _, _ -> listOf("common", "rare", "epic", "legendary") }
                    execute<CommandSender> { sender, ctx, _ ->
                        giveItem(sender, ctx["player"], ctx["itemId"], ctx["rarity"])
                    }
                }
            }
        }
    }

    @CommandBody
    val reroll = subCommand {
        execute<Player> { sender, _, _ ->
            rerollHeld(sender, null)
        }
        dynamic("rarity") {
            suggestion<Player> { _, _ -> listOf("common", "rare", "epic", "legendary") }
            execute<Player> { sender, ctx, _ ->
                rerollHeld(sender, ctx["rarity"])
            }
        }
    }

    @CommandBody
    val rebuild = subCommand {
        execute<Player> { sender, _, _ ->
            val hand = sender.inventory.itemInMainHand
            if (AetherItemAPI.rebuildDisplay(hand, sender, force = true)) {
                sender.sendMessage("§a[AetherItemLib] 已强制刷新手持物品的显示模板与 Lore（保留实例 ID / 词条 / 绑定）。")
            } else {
                sender.sendMessage("§c[AetherItemLib] 手持物品不是有效的 AetherItemLib 物品。")
            }
        }
    }

    @CommandBody
    val loot = subCommand {
        dynamic("tableId") {
            suggestion<CommandSender> { _, _ -> AetherItemAPI.getLootTableIds() }
            execute<Player> { sender, ctx, _ ->
                rollLootToPlayer(sender, ctx["tableId"], sender)
            }
            dynamic("player") {
                suggestion<CommandSender> { _, _ -> Bukkit.getOnlinePlayers().map { it.name } }
                execute<CommandSender> { sender, ctx, _ ->
                    val target = Bukkit.getPlayerExact(ctx["player"]) ?: run {
                        sender.sendMessage("§c玩家不在线: ${ctx["player"]}")
                        return@execute
                    }
                    rollLootToPlayer(sender, ctx["tableId"], target)
                }
            }
        }
    }

    private fun rerollHeld(player: Player, rarityRaw: String?) {
        val hand = player.inventory.itemInMainHand
        if (AetherItemAPI.rerollAffixes(hand, rarityRaw, player)) {
            val label = rarityRaw?.let { ItemRarity.parse(it).let { r -> "${r.colorCode}[${r.displayName}]" } } ?: "原品质"
            player.sendMessage("§a[AetherItemLib] 已重铸手持物品词条（品质: $label§a）。")
        } else {
            player.sendMessage("§c[AetherItemLib] 手持物品不是有效的 AetherItemLib 物品。")
        }
    }

    private fun rollLootToPlayer(sender: CommandSender, tableId: String, target: Player) {
        val drops = AetherItemAPI.rollLoot(tableId, target)
        if (drops.isEmpty()) {
            sender.sendMessage("§e[AetherItemLib] 战利品表 §f$tableId §e未掉落任何物品（不存在或未命中概率）。")
            return
        }
        drops.forEach { target.inventory.addItem(it) }
        sender.sendMessage("§a[AetherItemLib] 已从 §f$tableId §a抽取 §e${drops.size} §a件战利品发放给 §f${target.name}§a。")
    }

    private fun giveItem(sender: CommandSender, targetName: String, itemId: String, rarityRaw: String) {
        val target = Bukkit.getPlayerExact(targetName) ?: run {
            sender.sendMessage("§c玩家不在线: $targetName")
            return
        }
        val rarity = ItemRarity.parse(rarityRaw)
        val stack = AetherItemAPI.generateItem(itemId, rarity, target) ?: run {
            sender.sendMessage("§c未找到物品 ID: $itemId")
            return
        }
        target.inventory.addItem(stack)
        sender.sendMessage("§a[AetherItemLib] 已发放 ${rarity.colorCode}[${rarity.displayName}] $itemId §a给 ${target.name}")
    }
}
