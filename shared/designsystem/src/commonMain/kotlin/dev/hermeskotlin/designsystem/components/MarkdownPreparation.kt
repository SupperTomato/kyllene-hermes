package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** [content] is [source] made ready for the Markdown renderer; it also stands in for a streaming continuation. */
internal data class PreparedMarkdown(val source: String, val content: String) {
    fun visibleFor(text: String, streaming: Boolean): String? =
        content.takeIf { source == text || (streaming && text.startsWith(source)) }
}

/**
 * The prepared Markdown of recent texts, newest kept: a reply scrolled back into view, or one that just settled,
 * is drawn at once from here. Composition-thread only. Both the source and the prepared text count toward its budget.
 */
internal class MarkdownPreparationCache(private val maxEntries: Int = 32, private val maxCharacters: Int = 512_000) {
    private val entries = LinkedHashMap<String, PreparedMarkdown>()
    private var characters = 0L

    init {
        require(maxEntries > 0 && maxCharacters > 0)
    }

    fun cached(text: String): PreparedMarkdown? {
        val hit = entries.remove(text) ?: return null
        entries[text] = hit
        return hit
    }

    fun put(prepared: PreparedMarkdown) {
        val weight = prepared.weight
        // One very large reply mustn't push out all the useful small ones, or be kept for ever.
        if (weight > maxCharacters) return
        entries.remove(prepared.source)?.let { characters -= it.weight }
        entries[prepared.source] = prepared
        characters += weight
        while (entries.size > maxEntries || characters > maxCharacters) {
            characters -= entries.remove(entries.keys.first())!!.weight
        }
    }

    val size: Int get() = entries.size

    private val PreparedMarkdown.weight: Long get() = source.length.toLong() + content.length
}

/** Prepares [text] on [dispatcher]; coming back is cancellable, so a replaced text never publishes. */
internal suspend fun prepareMarkdown(
    text: String,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    prepare: (String) -> String,
): PreparedMarkdown = withContext(dispatcher) {
    val content = prepare(text)
    ensureActive()
    PreparedMarkdown(text, content)
}

/** Settled text up to this long is prepared as it's drawn, so short replies never change height after they show. */
internal const val IMMEDIATE_MARKDOWN_LIMIT = 2_048

private val markdownPreparations = MarkdownPreparationCache()

/**
 * [text] prepared by [prepare] for the renderer. Short settled text is prepared at once; a streaming or long reply
 * off the main thread, keeping what was ready of it until the new text is, and reusing a recent preparation.
 */
@Composable
internal fun rememberPreparedMarkdown(text: String, streaming: Boolean, prepare: (String) -> String): String {
    val immediate = !streaming && text.length <= IMMEDIATE_MARKDOWN_LIMIT
    val exact = remember(text, immediate) {
        markdownPreparations.cached(text) ?: if (immediate) {
            PreparedMarkdown(text, prepare(text)).also(markdownPreparations::put)
        } else null
    }
    var ready by remember { mutableStateOf<PreparedMarkdown?>(null) }
    LaunchedEffect(text, exact) {
        if (exact == null) {
            val prepared = prepareMarkdown(text, prepare = prepare)
            markdownPreparations.put(prepared)
            ready = prepared
        } else ready = exact
    }
    // A text that isn't this one's continuation starts empty rather than showing another source.
    return exact?.content ?: ready?.visibleFor(text, streaming).orEmpty()
}
