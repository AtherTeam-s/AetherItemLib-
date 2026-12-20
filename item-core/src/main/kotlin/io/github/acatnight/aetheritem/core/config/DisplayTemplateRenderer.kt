package io.github.acatnight.aetheritem.core.config

import io.github.acatnight.aetheritem.core.api.ItemDataNode
import io.github.acatnight.aetheritem.core.api.RenderEntryContext
import io.github.acatnight.aetheritem.core.api.RenderEntryRenderer
import kotlin.math.roundToInt

/**
 * Lightweight display template renderer inspired by Overture's `displays/` + `data-mapper` + `<ns:key>` hooks.
 * Supports:
 * - `{var}` variable substitution
 * - `percent(num, denom)` mapper helper
 * - `bar(cur, max, len)` progress bar helper
 * - `<namespace:key>` dynamic Lore entry expansion
 */
object DisplayTemplateRenderer {

    private val varRegex = Regex("""\{([a-zA-Z0-9_\-.]+)}""")
    private val entryRegex = Regex("""^\s*<([a-z0-9_.\-]+:[a-z0-9_.\-]+)(?:\s+([^>]*))?>\s*$""")
    private val percentRegex = Regex("""^percent\(\s*([^,]+)\s*,\s*([^)]+)\s*\)$""")
    private val barRegex = Regex("""^bar\(\s*([^,]+)\s*,\s*([^,]+)\s*,\s*(\d+)\s*\)$""")

    fun evaluateDataMapper(
        mapper: Map<String, String>,
        rawVars: Map<String, Any?>,
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        rawVars.forEach { (k, v) -> out[k] = v?.toString() ?: "" }

        for ((key, expr) in mapper) {
            val resolved = replaceVars(expr, out)
            val pct = percentRegex.matchEntire(resolved)
            val bar = barRegex.matchEntire(resolved)
            out[key] = when {
                pct != null -> {
                    val num = pct.groupValues[1].toDoubleOrNull() ?: 0.0
                    val den = pct.groupValues[2].toDoubleOrNull() ?: 1.0
                    if (den <= 0.0) "0%" else "${((num / den) * 100.0).roundToInt()}%"
                }
                bar != null -> {
                    val cur = bar.groupValues[1].toDoubleOrNull() ?: 0.0
                    val max = (bar.groupValues[2].toDoubleOrNull() ?: 1.0).coerceAtLeast(1e-6)
                    val len = bar.groupValues[3].toIntOrNull()?.coerceIn(4, 32) ?: 10
                    val filled = ((cur / max).coerceIn(0.0, 1.0) * len).roundToInt()
                    "§a" + "|".repeat(filled) + "§8" + "|".repeat((len - filled).coerceAtLeast(0))
                }
                else -> resolved
            }
        }
        return out
    }

    fun renderLine(template: String, vars: Map<String, String>): String = replaceVars(template, vars)

    fun renderLore(
        templateLines: List<String>,
        vars: Map<String, String>,
        itemId: String,
        definition: ItemDataNode.Compound,
        instanceData: Map<String, Any?>,
        renderEntries: Map<String, RenderEntryRenderer>,
    ): List<String> {
        val out = mutableListOf<String>()
        for (rawLine in templateLines) {
            val match = entryRegex.matchEntire(rawLine)
            if (match != null) {
                val key = match.groupValues[1]
                val args = match.groupValues[2].split(" ").filter { it.isNotBlank() }
                val renderer = renderEntries[key]
                if (renderer != null) {
                    out.addAll(renderer.render(RenderEntryContext(itemId, definition, instanceData, args)))
                }
            } else {
                out.add(replaceVars(rawLine, vars))
            }
        }
        return out
    }

    private fun replaceVars(input: String, vars: Map<String, String>): String =
        varRegex.replace(input) { m -> vars[m.groupValues[1]] ?: m.value }
}
