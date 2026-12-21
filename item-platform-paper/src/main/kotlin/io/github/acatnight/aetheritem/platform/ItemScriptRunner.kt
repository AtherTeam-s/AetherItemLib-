package io.github.acatnight.aetheritem.platform

import io.github.acatnight.aetheritem.core.script.*
import org.bukkit.Bukkit
import org.bukkit.Sound
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import taboolib.common.platform.function.warning
import taboolib.module.chat.colored
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Executes sandboxed JS item scripts (`aetheritem:scripts`) with per-player cooldown,
 * probability roll, and safe host action helpers.
 */
object ItemScriptRunner {

    private val cooldowns = ConcurrentHashMap<String, Long>()

    /**
     * Triggers an item script binding if defined on the item.
     * Returns `true` if the binding requests `cancel_event: true`.
     */
    fun trigger(
        trigger: ItemScriptTrigger,
        player: Player,
        item: ItemStack?,
        target: LivingEntity? = null,
    ): Boolean {
        val itemId = ItemLibraryManager.getItemId(item) ?: return false
        val def = ItemLibraryManager.getDefinition(itemId) ?: return false
        val binding = ItemScriptParser.parse(def)[trigger] ?: return false

        val cdKey = "${player.uniqueId}:$itemId:${trigger.key}"
        val now = System.currentTimeMillis()
        if (binding.cooldownMs > 0L) {
            val nextAllowed = cooldowns[cdKey] ?: 0L
            if (now < nextAllowed) return false
        }

        if (binding.chance < 1.0 && Random.nextDouble() > binding.chance) return false

        val program = ItemLibraryManager.getCompiledScript(binding.scriptPath) ?: return false
        if (binding.cooldownMs > 0L) {
            cooldowns[cdKey] = now + binding.cooldownMs
        }

        runCatching {
            val interp = JsInterpreter()
            val env = interp.createRootEnv()
            val ctxMap = linkedMapOf<String, Any?>(
                "itemId" to itemId,
                "trigger" to trigger.key,
                "playerName" to player.name,
                "targetName" to (target?.name ?: ""),
                "args" to binding.args.toMutableMap(),
            )
            env.define("ctx", ctxMap, isConst = true)
            env.define("message", JsCallable { args, _ ->
                val text = args.firstOrNull()?.toString() ?: ""
                if (text.isNotEmpty()) player.sendMessage(text.colored())
                null
            }, isConst = true)
            env.define("damage", JsCallable { args, _ ->
                val amount = (args.firstOrNull() as? Number)?.toDouble() ?: 0.0
                if (target != null && amount > 0.0 && !target.isDead) {
                    target.damage(amount, player)
                }
                null
            }, isConst = true)
            env.define("heal", JsCallable { args, _ ->
                val amount = (args.firstOrNull() as? Number)?.toDouble() ?: 0.0
                if (amount > 0.0 && !player.isDead) {
                    val maxHp = player.maxHealth
                    player.health = (player.health + amount).coerceAtMost(maxHp)
                }
                null
            }, isConst = true)
            env.define("sound", JsCallable { args, _ ->
                val name = args.firstOrNull()?.toString()?.uppercase() ?: return@JsCallable null
                val vol = (args.getOrNull(1) as? Number)?.toFloat() ?: 1.0f
                val pitch = (args.getOrNull(2) as? Number)?.toFloat() ?: 1.0f
                val sound = runCatching { Sound.valueOf(name) }.getOrNull() ?: return@JsCallable null
                player.playSound(player.location, sound, vol, pitch)
                null
            }, isConst = true)
            env.define("command", JsCallable { args, _ ->
                val raw = args.firstOrNull()?.toString()?.replace("{player}", player.name)?.trim() ?: ""
                if (raw.isNotEmpty()) {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), raw)
                }
                null
            }, isConst = true)
            interp.load(program, env)
        }.onFailure { ex ->
            warning("[AetherItemLib] Script '${binding.scriptPath}' failed for $itemId (${trigger.key}): ${ex.message}")
        }

        return binding.cancelEvent
    }

    fun clearPlayer(uuid: UUID) {
        val prefix = "$uuid:"
        cooldowns.keys.removeIf { it.startsWith(prefix) }
    }
}
