package io.github.acatnight.aetheritem.platform

import com.google.gson.Gson
import io.github.acatnight.aetheritem.core.affix.AffixPoolEntry
import io.github.acatnight.aetheritem.core.affix.AffixRoller
import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.core.api.*
import io.github.acatnight.aetheritem.core.config.DisplayTemplateRenderer
import io.github.acatnight.aetheritem.core.stat.DamageTag
import io.github.acatnight.aetheritem.core.stat.ModifierOp
import io.github.acatnight.aetheritem.core.stat.StatId
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import taboolib.common.platform.function.getDataFolder
import taboolib.common.platform.function.warning
import taboolib.module.chat.colored
import taboolib.module.configuration.Configuration
import taboolib.module.nms.ItemTagData
import taboolib.module.nms.getItemTag
import java.io.File
import java.util.UUID

data class DisplayTemplate(
    val id: String,
    val nameTemplate: String,
    val loreTemplate: List<String>,
)

/**
 * Loads Overture-style `items/` (with `__group__.yml` inheritance), `displays/`, and `registry/affixes.yml`.
 */
object ItemLibraryManager {

    const val KEY_ITEM_ID = "aetheritem.id"
    const val KEY_INSTANCE_ID = "aetheritem.instance_id"
    const val KEY_RARITY = "aetheritem.rarity"
    const val KEY_AFFIXES = "aetheritem.affixes"

    private val gson = Gson()

    @Volatile
    private var definitions: Map<String, ItemDataNode.Compound> = emptyMap()

    @Volatile
    private var displays: Map<String, DisplayTemplate> = emptyMap()

    @Volatile
    private var affixPool: List<AffixPoolEntry> = emptyList()

    fun allItemIds(): Set<String> = definitions.keys
    fun getDefinition(id: String): ItemDataNode.Compound? = definitions[id]
    fun toJson(node: ItemDataNode.Compound): String = gson.toJson(unwrap(node))

    fun getItemId(item: ItemStack?): String? {
        if (item == null || item.type.isAir) return null
        return item.getItemTag().getDeep(KEY_ITEM_ID)?.asString()?.takeIf { it.isNotBlank() }
    }

    fun reloadAll(): ReloadReport {
        val start = System.currentTimeMillis()
        releaseDefaults()
        val issues = mutableListOf<ReloadIssue>()

        val nextDisplays = loadDisplays(issues)
        val nextAffixes = loadAffixPool(issues)
        val nextDefs = loadItems(issues)

        displays = nextDisplays
        affixPool = nextAffixes
        if (issues.none { it.fatal }) {
            definitions = nextDefs
        } else {
            warning("[AetherItemLib] Retained previous item definitions due to fatal reload errors.")
        }

        return ReloadReport(
            itemsLoaded = definitions.size,
            displaysLoaded = displays.size,
            affixesLoaded = affixPool.size,
            issues = issues,
            durationMs = System.currentTimeMillis() - start,
        )
    }

    fun generateItem(id: String, rarity: ItemRarity = ItemRarity.COMMON, player: Player? = null): ItemStack? {
        val def = definitions[id] ?: return null
        val iconStr = def.getString("icon", "minecraft:iron_ingot").removePrefix("minecraft:").uppercase()
        val mat = runCatching { Material.valueOf(iconStr) }.getOrDefault(Material.IRON_INGOT)
        val stack = ItemStack(mat, 1)

        val rolled = AffixRoller.roll(rarity, affixPool)
        val affixesFormatted = rolled.map { AffixRoller.formatModifier(it) }
        val instanceId = UUID.randomUUID().toString().substring(0, 12)

        val rawVars = LinkedHashMap<String, Any?>()
        rawVars["item_id"] = id
        rawVars["rarity"] = rarity.name
        rawVars["rarity_name"] = rarity.displayName
        rawVars["rarity_color"] = rarity.colorCode
        rawVars["player"] = player?.name ?: ""
        def.getCompound("name")?.entries?.forEach { (k, v) -> rawVars[k] = unwrap(v) }
        def.getCompound("data")?.entries?.forEach { (k, v) -> rawVars[k] = unwrap(v) }

        val mapper = def.getCompound("data-mapper")?.entries
            ?.mapValues { it.value.let { n -> (n as? ItemDataNode.Str)?.value ?: "" } }
            ?: emptyMap()
        val vars = DisplayTemplateRenderer.evaluateDataMapper(mapper, rawVars)

        val displayId = def.getString("display")
        val tpl = displays[displayId]
        val meta = stack.itemMeta
        val displayName = if (tpl != null) {
            DisplayTemplateRenderer.renderLine(tpl.nameTemplate, vars)
        } else {
            "${rarity.colorCode}${vars["item_name"] ?: id}"
        }
        meta?.setDisplayName(displayName.colored())

        val instanceData = mapOf<String, Any?>(
            "affixesFormatted" to affixesFormatted,
            "rarity" to rarity.name,
            "instanceId" to instanceId,
        )
        val loreLines = if (tpl != null) {
            DisplayTemplateRenderer.renderLore(
                templateLines = tpl.loreTemplate,
                vars = vars,
                itemId = id,
                definition = def,
                instanceData = instanceData,
                renderEntries = AetherItemAPI.allRenderEntries(),
            )
        } else {
            def.getCompound("lore")?.getStringList("item_desc") ?: emptyList()
        }
        meta?.lore = loreLines.map { it.colored() }
        stack.itemMeta = meta

        val tag = stack.getItemTag()
        tag.putDeep(KEY_ITEM_ID, ItemTagData(id))
        tag.putDeep(KEY_INSTANCE_ID, ItemTagData(instanceId))
        tag.putDeep(KEY_RARITY, ItemTagData(rarity.name))
        if (rolled.isNotEmpty()) {
            tag.putDeep(KEY_AFFIXES, ItemTagData(gson.toJson(rolled)))
        }
        tag.saveTo(stack)
        return stack
    }

    private fun releaseDefaults() {
        val defaults = listOf(
            "displays/rpg_weapon.yml",
            "items/weapons/__group__.yml",
            "items/weapons/iron_shortsword.yml",
            "items/wands/__group__.yml",
            "items/wands/apprentice_wand.yml",
            "registry/affixes.yml",
        )
        val cl = ItemLibraryManager::class.java.classLoader
        for (rel in defaults) {
            val f = File(getDataFolder(), rel)
            if (!f.exists()) {
                f.parentFile?.mkdirs()
                cl.getResourceAsStream(rel)?.use { it.copyTo(f.outputStream()) }
            }
        }
    }

    private fun loadDisplays(issues: MutableList<ReloadIssue>): Map<String, DisplayTemplate> {
        val dir = File(getDataFolder(), "displays")
        if (!dir.exists()) return emptyMap()
        val out = linkedMapOf<String, DisplayTemplate>()
        dir.listFiles { f -> f.isFile && (f.name.endsWith(".yml") || f.name.endsWith(".yaml")) }
            ?.sortedBy { it.name }
            ?.forEach { file ->
                val cfg = Configuration.loadFromFile(file)
                for (id in cfg.getKeys(false)) {
                    val sec = cfg.getConfigurationSection(id) ?: continue
                    val nameTpl = sec.getString("name", "&f{item_name}") ?: "&f{item_name}"
                    val loreTpl = sec.getStringList("lore")
                    out[id] = DisplayTemplate(id, nameTpl, loreTpl)
                }
            }
        return out
    }

    private fun loadAffixPool(issues: MutableList<ReloadIssue>): List<AffixPoolEntry> {
        val file = File(getDataFolder(), "registry/affixes.yml")
        if (!file.exists()) return emptyList()
        val cfg = Configuration.loadFromFile(file)
        val sec = cfg.getConfigurationSection("affixes") ?: return emptyList()
        val list = mutableListOf<AffixPoolEntry>()
        for (id in sec.getKeys(false)) {
            val entry = sec.getConfigurationSection(id) ?: continue
            val statRaw = entry.getString("stat")?.trim()?.takeIf { it.isNotEmpty() }
            if (statRaw == null) {
                issues += ReloadIssue("registry/affixes.yml", id, "stat", "missing stat")
                continue
            }
            val op = runCatching { ModifierOp.valueOf(entry.getString("op", "FLAT")!!.uppercase()) }
                .getOrDefault(ModifierOp.FLAT)
            val tags = entry.getStringList("required-tags").mapNotNull { t -> t.trim().takeIf { it.isNotEmpty() }?.let(DamageTag::of) }.toSet()
            list += AffixPoolEntry(id, StatId.of(statRaw), op, entry.getDouble("min", 1.0), entry.getDouble("max", 1.0), tags, entry.getDouble("weight", 1.0))
        }
        return list
    }

    private fun loadItems(issues: MutableList<ReloadIssue>): Map<String, ItemDataNode.Compound> {
        val rootDir = File(getDataFolder(), "items")
        if (!rootDir.exists()) return emptyMap()
        val out = linkedMapOf<String, ItemDataNode.Compound>()
        walkItemDir(rootDir, ItemDataNode.Compound(emptyMap()), out, issues)
        return out
    }

    private fun walkItemDir(
        dir: File,
        parentGroup: ItemDataNode.Compound,
        out: MutableMap<String, ItemDataNode.Compound>,
        issues: MutableList<ReloadIssue>,
    ) {
        val groupFile = File(dir, "__group__.yml")
        val currentGroup = if (groupFile.exists() && groupFile.isFile) {
            val cfg = Configuration.loadFromFile(groupFile)
            val node = ItemDataNode.fromAny(cfg.toMap()) as? ItemDataNode.Compound ?: ItemDataNode.Compound(emptyMap())
            parentGroup.deepMerge(node)
        } else {
            parentGroup
        }

        val files = dir.listFiles()?.sortedBy { it.name } ?: return
        for (f in files) {
            if (f.isDirectory) {
                walkItemDir(f, currentGroup, out, issues)
            } else if (f.isFile && f.name != "__group__.yml" && (f.name.endsWith(".yml") || f.name.endsWith(".yaml"))) {
                val cfg = Configuration.loadFromFile(f)
                for (id in cfg.getKeys(false)) {
                    val sec = cfg.getConfigurationSection(id) ?: continue
                    val rawNode = ItemDataNode.fromAny(sec.toMap()) as? ItemDataNode.Compound ?: continue
                    val merged = currentGroup.deepMerge(rawNode)

                    // Validate any registered namespaced ItemComponentCodec
                    val comps = merged.getCompound("components")
                    var valid = true
                    if (comps != null) {
                        for ((compKey, compVal) in comps.entries) {
                            val codec = AetherItemAPI.getCodec(compKey) ?: continue
                            val compObj = compVal as? ItemDataNode.Compound ?: continue
                            when (val res = codec.decode(ComponentDecodeContext(compKey, id, compObj, "${f.name}#$id.components.$compKey"))) {
                                is ComponentDecodeResult.Failure -> {
                                    valid = false
                                    res.issues.forEach {
                                        issues += ReloadIssue(f.name, id, "components.$compKey.${it.path}", it.message)
                                    }
                                }
                                is ComponentDecodeResult.Success -> Unit
                            }
                        }
                    }
                    if (valid) out[id] = merged
                }
            }
        }
    }

    private fun unwrap(node: ItemDataNode): Any? = when (node) {
        ItemDataNode.Null -> null
        is ItemDataNode.Bool -> node.value
        is ItemDataNode.Num -> if (node.value == node.value.toLong().toDouble()) node.value.toLong() else node.value
        is ItemDataNode.Str -> node.value
        is ItemDataNode.ListNode -> node.items.map { unwrap(it) }
        is ItemDataNode.Compound -> node.entries.mapValues { unwrap(it.value) }
    }
}
