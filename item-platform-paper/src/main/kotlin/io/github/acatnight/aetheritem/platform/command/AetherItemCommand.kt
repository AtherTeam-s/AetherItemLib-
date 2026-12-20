package io.github.acatnight.aetheritem.platform.command

import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.platform.AetherItemAPI
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import taboolib.common.platform.command.*
import taboolib.expansion.createHelper

@CommandHeader(
    name = "aetheritem",
    aliases = ["ai"],
    permission = "aetheritem.admin",
    description = "AetherItemLib main command",
)
object AetherItemCommand {

    @CommandBody
    val main = mainCommand {
        createHelper()
    }

    @CommandBody
    val list = subCommand {
        execute<CommandSender> { sender, _, _ ->
            val ids = AetherItemAPI.getItemIds()
            sender.sendMessage("§6[AetherItemLib] §7已加载物品 (${ids.size}): §f${ids.joinToString(", ")}")
        }
    }

    @CommandBody
    val reload = subCommand {
        execute<CommandSender> { sender, _, _ ->
            val report = AetherItemAPI.reload()
            if (report.hasFatalErrors) {
                sender.sendMessage("§c[AetherItemLib] 重载存在 ${report.issues.size} 处错误（已保留旧快照）：")
                report.issues.take(8).forEach {
                    sender.sendMessage("§7  - §c${it.sourceFile}#${it.entryId}.${it.field}: ${it.message}")
                }
            } else {
                sender.sendMessage("§a[AetherItemLib] 重载成功: ${report.itemsLoaded} 物品 / ${report.displaysLoaded} 模板 / ${report.affixesLoaded} 副词条 (${report.durationMs}ms)")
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
