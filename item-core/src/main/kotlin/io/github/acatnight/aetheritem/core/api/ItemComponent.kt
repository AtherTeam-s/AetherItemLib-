package io.github.acatnight.aetheritem.core.api

/**
 * Namespaced component codec allowing external plugins (AetherRPG, AetherEngine, etc.)
 * to attach strongly validated data blocks inside any AetherItemLib item YAML.
 */
interface ItemComponentCodec {
    val schemaVersion: Int
    fun decode(context: ComponentDecodeContext): ComponentDecodeResult
}

data class ComponentDecodeContext(
    val componentKey: String,
    val itemId: String,
    val source: ItemDataNode.Compound,
    val sourcePath: String,
)

data class ComponentIssue(
    val path: String = "",
    val message: String,
)

sealed interface ComponentDecodeResult {
    data class Success(
        val definition: ItemDataNode.Compound,
        val warnings: List<ComponentIssue> = emptyList(),
    ) : ComponentDecodeResult

    data class Failure(val issues: List<ComponentIssue>) : ComponentDecodeResult
}

/**
 * Context passed to `<namespace:key>` dynamic Lore render entries.
 */
data class RenderEntryContext(
    val itemId: String,
    val definition: ItemDataNode.Compound,
    val instanceData: Map<String, Any?>,
    val args: List<String> = emptyList(),
)

fun interface RenderEntryRenderer {
    fun render(context: RenderEntryContext): List<String>
}

data class ReloadIssue(
    val sourceFile: String,
    val entryId: String,
    val field: String,
    val message: String,
    val fatal: Boolean = true,
)

data class ReloadReport(
    val itemsLoaded: Int,
    val displaysLoaded: Int,
    val affixesLoaded: Int,
    val issues: List<ReloadIssue>,
    val durationMs: Long,
) {
    val hasFatalErrors: Boolean get() = issues.any { it.fatal }
}

fun interface RegistrationHandle {
    fun unregister()
}
