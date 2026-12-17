package dev.hermeskotlin.core.models

/**
 * The catalog with the model ids typed into the picker and used before ([keys], `provider/id` as [starKey] has them)
 * listed under their providers like any other, as Hermes Desktop's "Custom model" rows are. A key whose provider the
 * catalog doesn't have is left out; one the catalog already lists isn't added twice.
 */
fun ModelCatalog.withCustomModels(keys: List<String>): ModelCatalog {
    if (keys.isEmpty()) return this
    val byProvider = keys.mapNotNull { key -> customModelKey(key) }.groupBy({ it.first }, { it.second })
    return copy(
        providers = providers.map { p ->
            val extra = byProvider[p.slug].orEmpty().filter { id -> p.models.none { it.id.equals(id, ignoreCase = true) } }.distinct()
            if (extra.isEmpty()) p else p.copy(models = p.models + extra.map { ModelOption(id = it, provider = p.slug) })
        },
    )
}

/** `provider/id` split at the provider (slugs have no `/`, model ids may). */
internal fun customModelKey(key: String): Pair<String, String>? {
    val at = key.indexOf('/')
    if (at <= 0 || at == key.lastIndex) return null
    return key.substring(0, at) to key.substring(at + 1)
}

/**
 * A model id typed into the picker's search that no model of [provider] has: offered as "Use <id>" on that provider
 * (the scoped one, else the chat's), since the gateway takes ids its catalog doesn't list. Null for a query that
 * can't be an id (blank, spaces) or one the provider already lists.
 */
fun ModelCatalog.customModelCandidate(query: String, scope: PickerScope, chatProvider: String?): ModelOption? {
    val id = query.trim()
    if (id.length < 2 || id.any { it.isWhitespace() }) return null
    val slug = (scope as? PickerScope.Provider)?.slug ?: chatProvider ?: currentProvider ?: return null
    val provider = providers.firstOrNull { it.slug == slug } ?: return null
    if (provider.models.any { it.id.equals(id, ignoreCase = true) }) return null
    return ModelOption(id = id, provider = slug)
}

/** These custom models with [pick] kept, newest first, when it isn't one of [catalog]'s own. */
fun List<String>.withCustomModel(pick: ModelOption, catalog: ModelCatalog?): List<String> {
    val listed = catalog?.providers?.firstOrNull { it.slug == pick.provider }?.models?.any { it.id == pick.id } == true
    if (listed && pick.starKey !in this) return this
    return (listOf(pick.starKey) + (this - pick.starKey)).take(CUSTOM_MODELS_KEPT)
}

private const val CUSTOM_MODELS_KEPT = 30
