package io.github.acatnight.aetheritem.platform

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import io.github.acatnight.aetheritem.core.affix.AffixPoolEntry
import io.github.acatnight.aetheritem.core.affix.AffixRoller
import io.github.acatnight.aetheritem.core.affix.ItemRarity
import io.github.acatnight.aetheritem.core.api.*
import io.github.acatnight.aetheritem.core.binding.BindType
import io.github.acatnight.aetheritem.core.config.DisplayTemplateRenderer
import io.github.acatnight.aetheritem.core.loot.LootEntry
import io.github.acatnight.aetheritem.core.loot.LootTable
import io.github.acatnight.aetheritem.core.loot.LootTableEngine
import io.github.acatnight.aetheritem.core.script.JsLexer
import io.github.acatnight.aetheritem.core.script.JsParser
import io.github.acatnight.aetheritem.core.script.JsProgram
import io.github.acatnight.aetheritem.core.stat.DamageTag
import io.github.acatnight.aetheritem.core.stat.ModifierOp
import io.github.acatnight.aetheritem.core.stat.StatId
import io.github.acatnight.aetheritem.core.stat.StatModifier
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

data class ItemGroupInfo(
    val key: String,
    val displayName: String,
    val iconMaterial: Material,
    val itemIds: List<String>,
)

/**
 * Loads Overture-style `items/` (with `__group__.yml` inheritance), `displays/`, and `registry/affixes.yml`.
 */
object ItemLibraryManager {

    const val KEY_ITEM_ID = "aetheritem.id"
    const val KEY_INSTANCE_ID = "aetheritem.instance_id"
    const val KEY_RARITY = "aetheritem.rarity"
    const val KEY_AFFIXES = "aetheritem.affixes"
    const val KEY_REV = "aetheritem.rev"
    const val KEY_BIND = "aetheritem.bind"
    const val KEY_BOUND_OWNER = "aetheritem.bound_owner"
    const val CURRENT_REV = 2

    private val gson = Gson()
    private val affixListType = object : TypeToken<List<StatModifier>>() {}.type

    @Volatile
    private var definitions: Map<String, ItemDataNode.Compound> = emptyMap()

    @Volatile
    private var itemGroups: List<ItemGroupInfo> = emptyList()

    @Volatile
    private var displays: Map<String, DisplayTemplate> = emptyMap()

    @Volatile
    private var affixPool: List<AffixPoolEntry> = emptyList()

    @Volatile
    private var lootTables: Map<String, LootTable> = emptyMap()

    @Volatile
    private var compiledScripts: Map<String, JsProgram> = emptyMap()

    @Volatile
    var autoRebuildOnHold: Boolean = true
        private set

    fun allItemIds(): Set<String> = definitions.keys
    fun allGroups(): List<ItemGroupInfo> = itemGroups
    fun getGroup(key: String): ItemGroupInfo? = itemGroups.firstOrNull { it.key.equals(key, ignoreCase = true) }
    fun allLootTableIds(): Set<String> = lootTables.keys
    fun getDefinition(id: String): ItemDataNode.Compound? = definitions[id]
    fun getCompiledScript(path: String): JsProgram? = compiledScripts[path.replace('\\', '/').trim()]
    fun toJson(node: ItemDataNode.Compound): String = gson.toJson(unwrap(node))

    fun getItemId(item: ItemStack?): String? {
        if (item == null || item.type.isAir) return null
        return item.getItemTag().getDeep(KEY_ITEM_ID)?.asString()?.takeIf { it.isNotBlank() }
    }

    fun isTradable(item: ItemStack?): Boolean {
        if (item == null || item.type.isAir) return true
        val tag = item.getItemTag()
        val bindRaw = tag.getDeep(KEY_BIND)?.asString()
        val owner = tag.getDeep(KEY_BOUND_OWNER)?.asString()
        return BindType.isTradable(BindType.parse(bindRaw), owner)
    }

    fun reloadAll(): ReloadReport {
        val start = System.currentTimeMillis()
        releaseDefaults()
        val issues = mutableListOf<ReloadIssue>()

        loadConfig()
        val nextDisplays = loadDisplays(issues)
        val nextAffixes = loadAffixPool(issues)
        val nextGroupBuckets = linkedMapOf<String, MutableList<String>>()
        val nextGroupMeta = linkedMapOf<String, Pair<String?, Material?>>()
        val nextDefs = loadItems(issues, nextGroupBuckets, nextGroupMeta)
        val nextLoot = loadLootTables(issues)
        val nextScripts = loadScripts(issues)

        displays = nextDisplays
        affixPool = nextAffixes
        lootTables = nextLoot
        compiledScripts = nextScripts
        if (issues.none { it.fatal }) {
            definitions = nextDefs
            itemGroups = buildGroupList(nextDefs, nextGroupBuckets, nextGroupMeta)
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

        val itemTags = def.getStringList("tags").toSet()
        val rolled = AffixRoller.roll(rarity, affixPool, itemTags = itemTags)
        val affixesFormatted = rolled.map { AffixRoller.formatModifier(it) }
        val instanceId = UUID.randomUUID().toString().substring(0, 12)

        val bindType = resolveBindType(def)
        applyDisplay(stack, id, def, rarity, instanceId, affixesFormatted, player)

        val tag = stack.getItemTag()
        tag.putDeep(KEY_ITEM_ID, ItemTagData(id))
        tag.putDeep(KEY_INSTANCE_ID, ItemTagData(instanceId))
        tag.putDeep(KEY_RARITY, ItemTagData(rarity.name))
        tag.putDeep(KEY_REV, ItemTagData(CURRENT_REV))
        if (bindType != BindType.NONE) {
            tag.putDeep(KEY_BIND, ItemTagData(bindType.name))
            if (bindType == BindType.PICKUP && player != null) {
                tag.putDeep(KEY_BOUND_OWNER, ItemTagData(player.uniqueId.toString()))
            }
        }
        if (rolled.isNotEmpty()) {
            tag.putDeep(KEY_AFFIXES, ItemTagData(gson.toJson(rolled)))
        }
        tag.saveTo(stack)
        return stack
    }

    /**
     * Rebuilds item display name and Lore from latest templates while preserving
     * `instanceId`, `rarity`, `affixes`, and binding owner.
     */
    fun rebuildDisplay(item: ItemStack, player: Player? = null, force: Boolean = false): Boolean {
        if (item.type.isAir) return false
        val tag = item.getItemTag()
        val id = tag.getDeep(KEY_ITEM_ID)?.asString()?.takeIf { it.isNotBlank() } ?: return false
        val storedRev = tag.getDeep(KEY_REV)?.asInt() ?: 0
        if (!force && storedRev >= CURRENT_REV) return false

        val def = definitions[id] ?: return false
        val rarity = ItemRarity.parse(tag.getDeep(KEY_RARITY)?.asString())
        val instanceId = tag.getDeep(KEY_INSTANCE_ID)?.asString()?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().substring(0, 12)
        val affixesJson = tag.getDeep(KEY_AFFIXES)?.asString()
        val rolled: List<StatModifier> = if (!affixesJson.isNullOrBlank()) {
            runCatching { gson.fromJson<List<StatModifier>>(affixesJson, affixListType) }.getOrNull() ?: emptyList()
        } else {
            emptyList()
        }
        val affixesFormatted = rolled.map { AffixRoller.formatModifier(it) }

        applyDisplay(stack = item, id = id, def = def, rarity = rarity, instanceId = instanceId, affixesFormatted = affixesFormatted, player = player)
        val updatedTag = item.getItemTag()
        updatedTag.putDeep(KEY_ITEM_ID, ItemTagData(id))
        updatedTag.putDeep(KEY_INSTANCE_ID, ItemTagData(instanceId))
        updatedTag.putDeep(KEY_RARITY, ItemTagData(rarity.name))
        updatedTag.putDeep(KEY_REV, ItemTagData(CURRENT_REV))
        if (rolled.isNotEmpty()) {
            updatedTag.putDeep(KEY_AFFIXES, ItemTagData(gson.toJson(rolled)))
        }
        tag.getDeep(KEY_BIND)?.let { updatedTag.putDeep(KEY_BIND, it) }
        tag.getDeep(KEY_BOUND_OWNER)?.let { updatedTag.putDeep(KEY_BOUND_OWNER, it) }
        updatedTag.saveTo(item)
        return true
    }

    /**
     * Re-rolls random sub-affixes while preserving `instanceId` and binding state.
     */
    fun rerollAffixes(item: ItemStack, rarityOverride: ItemRarity? = null, player: Player? = null): Boolean {
        if (item.type.isAir) return false
        val tag = item.getItemTag()
        val id = tag.getDeep(KEY_ITEM_ID)?.asString()?.takeIf { it.isNotBlank() } ?: return false
        val def = definitions[id] ?: return false

        val rarity = rarityOverride ?: ItemRarity.parse(tag.getDeep(KEY_RARITY)?.asString())
        val itemTags = def.getStringList("tags").toSet()
        val rolled = AffixRoller.roll(rarity, affixPool, itemTags = itemTags)
        tag.putDeep(KEY_RARITY, ItemTagData(rarity.name))
        if (rolled.isNotEmpty()) {
            tag.putDeep(KEY_AFFIXES, ItemTagData(gson.toJson(rolled)))
        } else {
            tag.removeDeep(KEY_AFFIXES)
        }
        tag.saveTo(item)
        return rebuildDisplay(item, player = player, force = true)
    }

    fun rollLoot(tableId: String, player: Player? = null): List<ItemStack> {
        val table = lootTables[tableId] ?: return emptyList()
        val drops = LootTableEngine.roll(table)
        val result = mutableListOf<ItemStack>()
        for (drop in drops) {
            val stack = generateItem(drop.itemId, drop.rarity, player) ?: continue
            stack.amount = drop.amount.coerceIn(1, stack.maxStackSize.coerceAtLeast(1))
            result += stack
        }
        return result
    }

    private fun resolveBindType(def: ItemDataNode.Compound): BindType {
        val raw = def.getCompound("components")?.getCompound("aetheritem:binding")?.getString("type")
        return BindType.parse(raw)
    }

    private fun applyDisplay(
        stack: ItemStack,
        id: String,
        def: ItemDataNode.Compound,
        rarity: ItemRarity,
        instanceId: String,
        affixesFormatted: List<String>,
        player: Player?,
    ) {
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
    }

    private fun releaseDefaults() {
        val defaults = listOf(
            "config.yml",
            "displays/rpg_weapon.yml",
            "displays/rpg_wand.yml",
            "items/weapons/__group__.yml",
            "items/weapons/iron_shortsword.yml",
            "items/wands/__group__.yml",
            "items/wands/apprentice_wand.yml",
            "items/cosmetics/__group__.yml",
            "items/cosmetics/void_wings_item.yml",
            "items/cosmetics/weapon_skin_nether_greatsword_item.yml",
            "items/cosmetics/wings_nether_soul_item.yml",
            "registry/affixes.yml",
            "loot/starter_drops.yml",
            "scripts/bleed_strike.js",
            "scripts/parry_dash.js",
            "scripts/wand_cast.js",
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

    private fun loadConfig() {
        val file = File(getDataFolder(), "config.yml")
        if (!file.exists()) return
        val cfg = Configuration.loadFromFile(file)
        autoRebuildOnHold = cfg.getBoolean("display.auto-rebuild-on-hold", true)
    }

    private fun loadLootTables(issues: MutableList<ReloadIssue>): Map<String, LootTable> {
        val dir = File(getDataFolder(), "loot")
        if (!dir.exists()) return emptyMap()
        val out = linkedMapOf<String, LootTable>()
        dir.listFiles { f -> f.isFile && (f.name.endsWith(".yml") || f.name.endsWith(".yaml")) }
            ?.sortedBy { it.name }
            ?.forEach { file ->
                val cfg = Configuration.loadFromFile(file)
                val sec = cfg.getConfigurationSection("loot-tables") ?: return@forEach
                for (id in sec.getKeys(false)) {
                    val tSec = sec.getConfigurationSection(id) ?: continue
                    val rolls = tSec.getInt("rolls", 1)
                    val chance = tSec.getDouble("chance", 1.0)
                    val rawEntries = tSec.getMapList("entries")
                    val entries = mutableListOf<LootEntry>()
                    for (map in rawEntries) {
                        val itemId = map["item"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                        if (itemId == null) {
                            issues += ReloadIssue("loot/${file.name}", id, "entries.item", "missing item id")
                            continue
                        }
                        val weight = (map["weight"] as? Number)?.toDouble() ?: 1.0
                        val min = (map["min"] as? Number)?.toInt() ?: 1
                        val max = (map["max"] as? Number)?.toInt() ?: min
                        @Suppress("UNCHECKED_CAST")
                        val rwMap = (map["rarity-weights"] as? Map<String, Any?>)
                            ?.mapNotNull { (k, v) ->
                                val num = (v as? Number)?.toDouble() ?: return@mapNotNull null
                                ItemRarity.parse(k) to num
                            }?.toMap()
                            ?.takeIf { it.isNotEmpty() }
                            ?: LootEntry.DEFAULT_RARITY_WEIGHTS
                        entries += LootEntry(itemId, weight, min, max, rwMap)
                    }
                    out[id] = LootTable(id, rolls, chance, entries)
                }
            }
        return out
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
            val group = entry.getString("group")?.trim()?.takeIf { it.isNotEmpty() }
            val allowedTags = entry.getStringList("allowed-tags").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            val excludedTags = entry.getStringList("excluded-tags").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            val tiers = linkedMapOf<ItemRarity, Pair<Double, Double>>()
            entry.getConfigurationSection("tiers")?.let { tierSec ->
                for (rk in tierSec.getKeys(false)) {
                    val nums = tierSec.getDoubleList(rk)
                    if (nums.size >= 2) {
                        tiers[ItemRarity.parse(rk)] = nums[0] to nums[1]
                    }
                }
            }
            val minVal = entry.getDouble("min", tiers.values.firstOrNull()?.first ?: 1.0)
            val maxVal = entry.getDouble("max", tiers.values.firstOrNull()?.second ?: minVal)
            list += AffixPoolEntry(
                id = id,
                stat = StatId.of(statRaw),
                op = op,
                min = minVal,
                max = maxVal,
                requiredTags = tags,
                weight = entry.getDouble("weight", 1.0),
                group = group,
                allowedTags = allowedTags,
                excludedTags = excludedTags,
                tiers = tiers,
            )
        }
        return list
    }

    private fun loadScripts(issues: MutableList<ReloadIssue>): Map<String, JsProgram> {
        val dir = File(getDataFolder(), "scripts")
        if (!dir.exists()) return emptyMap()
        val out = linkedMapOf<String, JsProgram>()
        dir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".js", ignoreCase = true) }
            .sortedBy { it.path }
            .forEach { file ->
                val rel = file.relativeTo(getDataFolder()).path.replace('\\', '/')
                runCatching {
                    val source = file.readText(Charsets.UTF_8)
                    val program = JsParser(JsLexer(source).tokenize()).parseProgram()
                    out[rel] = program
                }.onFailure { ex ->
                    issues += ReloadIssue(rel, rel, "syntax", ex.message ?: "JS parse error", fatal = false)
                }
            }
        return out
    }

    private fun loadItems(
        issues: MutableList<ReloadIssue>,
        groupBuckets: MutableMap<String, MutableList<String>>,
        groupMeta: MutableMap<String, Pair<String?, Material?>>,
    ): Map<String, ItemDataNode.Compound> {
        val rootDir = File(getDataFolder(), "items")
        if (!rootDir.exists()) return emptyMap()
        val out = linkedMapOf<String, ItemDataNode.Compound>()
        walkItemDir(rootDir, rootDir, ItemDataNode.Compound(emptyMap()), out, groupBuckets, groupMeta, issues)
        return out
    }

    private fun walkItemDir(
        rootDir: File,
        dir: File,
        parentGroup: ItemDataNode.Compound,
        out: MutableMap<String, ItemDataNode.Compound>,
        groupBuckets: MutableMap<String, MutableList<String>>,
        groupMeta: MutableMap<String, Pair<String?, Material?>>,
        issues: MutableList<ReloadIssue>,
    ) {
        val relGroup = if (dir == rootDir) "default" else dir.relativeTo(rootDir).path.replace('\\', '/')
        val groupFile = File(dir, "__group__.yml")
        val currentGroup = if (groupFile.exists() && groupFile.isFile) {
            val cfg = Configuration.loadFromFile(groupFile)
            val gName = cfg.getString("group_name")?.trim()?.takeIf { it.isNotEmpty() }
            val gIconStr = cfg.getString("group_icon")?.trim()?.removePrefix("minecraft:")?.uppercase()
            val gIcon = gIconStr?.let { runCatching { Material.valueOf(it) }.getOrNull() }
            if (gName != null || gIcon != null) {
                groupMeta[relGroup] = gName to gIcon
            }
            val node = ItemDataNode.fromAny(cfg.toMap()) as? ItemDataNode.Compound ?: ItemDataNode.Compound(emptyMap())
            parentGroup.deepMerge(node)
        } else {
            parentGroup
        }

        val files = dir.listFiles()?.sortedBy { it.name } ?: return
        for (f in files) {
            if (f.isDirectory) {
                walkItemDir(rootDir, f, currentGroup, out, groupBuckets, groupMeta, issues)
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
                    if (valid) {
                        out[id] = merged
                        groupBuckets.computeIfAbsent(relGroup) { mutableListOf() }.add(id)
                    }
                }
            }
        }
    }

    private fun buildGroupList(
        defs: Map<String, ItemDataNode.Compound>,
        buckets: Map<String, List<String>>,
        meta: Map<String, Pair<String?, Material?>>,
    ): List<ItemGroupInfo> {
        return buckets.entries
            .filter { it.value.isNotEmpty() }
            .sortedBy { it.key }
            .map { (key, ids) ->
                val custom = meta[key]
                val displayName = custom?.first ?: defaultGroupLabel(key)
                val firstDef = defs[ids.first()]
                val fallbackMat = firstDef?.getString("icon", "minecraft:chest")
                    ?.removePrefix("minecraft:")?.uppercase()
                    ?.let { runCatching { Material.valueOf(it) }.getOrNull() }
                    ?: Material.CHEST
                ItemGroupInfo(
                    key = key,
                    displayName = displayName,
                    iconMaterial = custom?.second ?: fallbackMat,
                    itemIds = ids.sorted(),
                )
            }
    }

    private fun defaultGroupLabel(key: String): String = when (key.lowercase()) {
        "default" -> "默认未分组"
        "cosmetics" -> "时装外观"
        "weapons" -> "神兵武器"
        "armor" -> "防具护甲"
        "consumables" -> "消耗补给"
        "materials" -> "锻造材料"
        "accessories" -> "饰品法宝"
        else -> key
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
