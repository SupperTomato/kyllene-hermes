package dev.hermeskotlin.core.models

/** What a starred or recent model is kept under: provider and id, since two providers can offer the same id. */
val ModelOption.starKey: String get() = "$provider/$id"

/**
 * One model as the picker lists it. The same model from several providers is one row with one [variants] entry
 * per provider, in catalog order: `anthropic/claude-opus-5.5` on Nous Portal and on OpenRouter and `claude-opus-5-5`
 * on Anthropic are all one "Opus 5.5" row.
 */
data class PickerModel(
    val name: String,
    val variants: List<ModelOption>,
    /** The provider this row is shown for in a section that mixes several (the shared local section). */
    val provider: String? = null,
) {
    fun isStarred(starred: Collection<String>): Boolean = variants.any { it.starKey in starred }

    /**
     * The provider a tap on the row picks: the one in use when this is the current model, else a starred one,
     * else the most recently used one, else the first.
     */
    fun preferred(provider: String?, id: String?, starred: Collection<String>, recent: List<String>): ModelOption =
        variants.firstOrNull { it.id == id && (provider == null || it.provider == provider) }
            ?: variants.firstOrNull { it.starKey in starred }
            ?: recent.firstNotNullOfOrNull { key -> variants.firstOrNull { it.starKey == key } }
            ?: variants.first()
}

/** Which models the picker lists: the ones you use, every model, one provider's, the local ones, or the free ones. */
sealed interface PickerScope {
    data object Yours : PickerScope
    data object All : PickerScope
    data class Provider(val slug: String) : PickerScope
    /** The local and custom endpoints ([ModelProvider.keyless]). */
    data object Local : PickerScope
    /** The cloud providers' free models. */
    data object Free : PickerScope
}

/**
 * The scope the picker shows: the [chosen] one while it still has something to show, else yours when there are
 * any ([hasYours]), else all. A search looks through every model, so it is never shown as a search of yours.
 */
fun pickerScope(chosen: PickerScope?, hasYours: Boolean, searching: Boolean): PickerScope {
    val scope = chosen?.takeIf { it != PickerScope.Yours || hasYours } ?: if (hasYours) PickerScope.Yours else PickerScope.All
    return if (searching && scope == PickerScope.Yours) PickerScope.All else scope
}

/** A run of picker rows under an optional heading; [provider] when they are all that provider's, named in the heading. */
data class PickerSection(val title: String?, val models: List<PickerModel>, val provider: String? = null)

/** The heading of the free models' section. */
const val FREE_SECTION = "Free to use"

/**
 * The heading of the local and custom endpoints' section: providers that run without a cloud key
 * ([ModelProvider.keyless]). Their models often have no price, so they would otherwise land in, or vanish between,
 * the free section and their provider's own.
 */
const val LOCAL_SECTION = "Local and custom"

/**
 * Every model of the catalog (or of [provider] only) as picker rows, the same model from different providers
 * merged into one row. Two models of one provider stay apart even when their names match.
 */
fun ModelCatalog.pickerModels(
    provider: String? = null,
    filter: (ModelOption) -> Boolean = { true },
    tagProvider: Boolean = false,
): List<PickerModel> {
    val rows = LinkedHashMap<String, MutableList<MutableList<ModelOption>>>()
    providers.filter { provider == null || it.slug == provider }.forEach { p ->
        p.models.filter(filter).forEach { model ->
            val sameModel = rows.getOrPut(sameModelKey(model.id)) { mutableListOf() }
            val row = sameModel.firstOrNull { row -> row.none { it.provider == model.provider } }
            if (row != null) row += model else sameModel += mutableListOf(model)
        }
    }
    return rows.values.flatten().map {
        PickerModel(displayModelName(it.first().id), it, provider = provider.takeIf { tagProvider })
    }
}

/** A cloud model that is free, for the free section: a free-priced local model belongs to the local one. */
private fun ModelCatalog.isCloudFree(model: ModelOption): Boolean =
    model.isFree && providers.none { p -> p.slug == model.provider && p.keyless }

/** The catalog offers at least one of the models kept under [keys] ([starKey]s). */
fun ModelCatalog.offersAny(keys: Collection<String>): Boolean =
    keys.isNotEmpty() && providers.any { p -> p.models.any { it.starKey in keys } }

/**
 * What the model picker shows for [query] in [scope].
 *
 * Without a query, [PickerScope.Yours] lists the [starred] models (in the order they were starred), then the
 * [current] model (a [starKey]) and the [recent] ones. [PickerScope.All] lists each chosen cloud provider's paid
 * models under its name (or, for a catalog that marks nothing chosen apart, every model), then the
 * [ModelProvider.keyless] local and custom endpoints together under [LOCAL_SECTION], each row tagged with its
 * provider, then the cloud providers' free models under [FREE_SECTION]. [PickerScope.Local] and
 * [PickerScope.Free] are those sections alone; a provider's scope lists all of its models.
 *
 * A query ranks models by how well their name or id matches: a name that starts with it first, then one with a
 * word that does, then one that has it anywhere. A query with digits also matches letters in order, so "op55"
 * finds Opus 5.5. Outside a provider's scope, typing the start of a provider's name also lists that provider's
 * other models, in a section of their own after the models that matched by name.
 * When [separateProviders] is true, each provider variant matches on its own.
 */
fun ModelCatalog.pickerSections(
    query: String,
    scope: PickerScope,
    starred: List<String> = emptyList(),
    recent: List<String> = emptyList(),
    current: String? = null,
    separateProviders: Boolean = false,
): List<PickerSection> {
    val needle = query.trim()
    val slug = (scope as? PickerScope.Provider)?.slug
    val scopedToLocal = scope == PickerScope.Local
    // The local rows are tagged with their endpoint, in the Local chip, its search and the All section alike.
    val localRows = providers.filter { it.keyless }.flatMap { p -> pickerModels(p.slug, tagProvider = true) }
    val models = when {
        scopedToLocal -> localRows
        separateProviders && slug == null -> providers.flatMap { pickerModels(it.slug) }
        else -> pickerModels(slug)
    }
    val sections = when {
        needle.isNotEmpty() -> search(needle, models, acrossProviders = slug == null && !scopedToLocal)
        scope == PickerScope.Yours -> {
            fun row(key: String) = models.firstOrNull { m -> m.variants.any { it.starKey == key } }
            val starredRows = starred.mapNotNull(::row).distinct()
            val recentRows = (listOfNotNull(current) + recent).mapNotNull(::row).distinct() - starredRows.toSet()
            listOf(PickerSection("Starred", starredRows), PickerSection("Recent", recentRows.take(RECENT_SHOWN)))
        }
        scope == PickerScope.All -> allSections()
        scopedToLocal -> listOf(PickerSection(null, localRows))
        scope == PickerScope.Free -> listOf(PickerSection(null, pickerModels(filter = ::isCloudFree)))
        else -> listOf(PickerSection(null, models, provider = slug))
    }
    return sections.filter { it.models.isNotEmpty() }
}

/**
 * [PickerScope.All] without a query. A catalog where nothing is told apart (no keyless provider, every provider
 * chosen: an older gateway) stays one list, as it always was; otherwise each chosen cloud provider gets a section.
 */
private fun ModelCatalog.allSections(): List<PickerSection> {
    val cloud = providers.filter { it.chosen && !it.keyless }
    val local = providers.filter { it.chosen && it.keyless }
    val freeOnly = providers.filter { !it.chosen && !it.keyless }
    if (local.isEmpty() && freeOnly.isEmpty()) return listOf(PickerSection(null, pickerModels()))
    val localSection = local.takeIf { it.isNotEmpty() }?.let { rows ->
        // One section for every local and custom endpoint, each row naming its provider.
        PickerSection(LOCAL_SECTION, rows.flatMap { p -> pickerModels(p.slug, tagProvider = true) })
    }
    // A cloud provider's free models show once, in the free section.
    return cloud.map { p ->
        PickerSection(displayProviderName(p.slug, p.name), pickerModels(p.slug, filter = { !it.isFree }), provider = p.slug)
    } + listOfNotNull(localSection) + PickerSection(FREE_SECTION, pickerModels(filter = ::isCloudFree))
}

/** This starred list with [row] starred ([pick] is the provider starred), or unstarred from every provider if it was. */
fun List<String>.toggleStar(row: PickerModel, pick: ModelOption): List<String> =
    if (row.isStarred(this)) this - row.variants.map { it.starKey }.toSet() else this + pick.starKey

/** This recent list with [pick] moved to the front, keeping the last few. */
fun List<String>.withRecent(pick: ModelOption): List<String> = (listOf(pick.starKey) + (this - pick.starKey)).take(RECENT_KEPT)

private fun ModelCatalog.search(needle: String, models: List<PickerModel>, acrossProviders: Boolean): List<PickerSection> {
    val digits = needle.any { it.isDigit() }
    val namedProviders = if (acrossProviders && needle.length >= 2) providers.filter { it.nameStartsWith(needle) } else emptyList()
    var scored = models.map { it to it.score(needle, fuzzy = digits) }.filter { it.second > 0 }
    // Letters in order are a last resort for words: "flash" shouldn't drag in every model with an f, l, a, s and h,
    // and "open" names providers rather than misspelling a model.
    if (scored.isEmpty() && !digits && namedProviders.isEmpty()) {
        scored = models.map { it to it.score(needle, fuzzy = true) }.filter { it.second > 0 }
    }
    val hits = scored.sortedByDescending { it.second }.map { it.first }
    val fromProviders = mutableListOf<PickerSection>()
    if (namedProviders.isNotEmpty()) {
        val shown = hits.toMutableSet()
        namedProviders.forEach { provider ->
            val rows = models.filter { m -> m !in shown && m.variants.any { it.provider == provider.slug } }
            shown += rows
            fromProviders += PickerSection("From ${displayProviderName(provider.slug, provider.name)}", rows)
        }
    }
    val titled = hits.isNotEmpty() && fromProviders.any { it.models.isNotEmpty() }
    return listOf(PickerSection(if (titled) "Models" else null, hits)) + fromProviders
}

/** 4: the name or id starts with [needle]; 3: a word in it does; 2: it's in there; 1 ([fuzzy]): its letters are, in order. */
private fun PickerModel.score(needle: String, fuzzy: Boolean): Int {
    val n = needle.lowercase()
    val texts = (listOf(name) + variants.flatMap { listOf(it.id, it.id.substringAfterLast('/')) }).map { it.lowercase() }
    val best = texts.maxOf { t ->
        when {
            t.startsWith(n) -> 4
            t.hasWordStartingWith(n) -> 3
            n in t -> 2
            else -> 0
        }
    }
    if (best > 0) return best
    val compactNeedle = n.compact()
    if (compactNeedle.isEmpty()) return 0
    val compactTexts = texts.map { it.compact() }
    // Letters in order only within the model's own name: across "anthropic/claude-sonnet", "open" would match.
    val names = (listOf(name) + variants.map { it.id.substringAfterLast('/') }).map { it.lowercase().compact() }
    return when {
        compactTexts.any { compactNeedle in it } -> 2
        fuzzy && compactNeedle.length >= 2 && names.any { compactNeedle.isSubsequenceOf(it) } -> 1
        else -> 0
    }
}

private fun ModelProvider.nameStartsWith(needle: String): Boolean {
    val n = needle.lowercase()
    return listOf(displayProviderName(slug, name), slug, name).any { it.lowercase().hasWordStartingWith(n) }
}

private fun String.hasWordStartingWith(needle: String): Boolean {
    var from = 0
    while (true) {
        val at = indexOf(needle, from)
        if (at < 0) return false
        if (at == 0 || !this[at - 1].isLetterOrDigit()) return true
        from = at + 1
    }
}

private fun String.compact(): String = filter { it.isLetterOrDigit() }

private fun String.isSubsequenceOf(text: String): Boolean {
    var i = 0
    for (c in text) if (i < length && this[i] == c) i++
    return i == length
}

/** The same model whatever a provider calls it: the part after the vendor prefix, dots read as dashes. */
private fun sameModelKey(id: String): String = id.trim().substringAfterLast('/').lowercase().replace('.', '-')

private const val RECENT_SHOWN = 5
private const val RECENT_KEPT = 8
