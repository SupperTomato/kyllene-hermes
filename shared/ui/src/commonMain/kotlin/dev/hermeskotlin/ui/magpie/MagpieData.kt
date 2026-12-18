package dev.hermeskotlin.ui.magpie

import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration

/** The Magpie page's view model, for its tabs; null outside the page (a preview gives its own). */
val LocalMagpie = staticCompositionLocalOf<MagpieViewModel?> { null }

/**
 * [route]'s reply with [query] (`days` to `"30"`, say), decoded by [decode] off the main thread: read when this
 * first shows, kept for the next time, and read again every [every] while on screen when given (the Live tab's
 * few seconds). A reply that can't be decoded comes back as an error, the last good value kept.
 *
 * ```
 * val traffic = rememberMagpie("usage-traffic", mapOf("days" to "30")) { it.decodeMagpie<TrafficReply>() }
 * MagpieLoaded(traffic) { reply -> TrafficView(reply) }
 * ```
 */
@Composable
fun <T : Any> rememberMagpie(
    route: String,
    query: Map<String, String> = emptyMap(),
    every: Duration? = null,
    decode: (JsonObject) -> T,
): MagpieLoad<T> {
    val magpie = LocalMagpie.current ?: return MagpieLoad(error = stringResource(Res.string.magpie_load_failed))
    val flow = remember(magpie, route, query) { magpie.reply(route, query) }
    val raw by flow.collectAsState()
    DisposableEffect(magpie, route, query) {
        magpie.show(route, query)
        onDispose { magpie.hide(route, query) }
    }
    if (every != null) {
        LaunchedEffect(magpie, route, query, every) {
            while (true) {
                delay(every)
                magpie.refresh(route, query)
            }
        }
    }
    val decoder by rememberUpdatedState(decode)
    val json = raw.value
    val decoded by produceState<Result<T>?>(initialValue = null, json) {
        if (json != null) {
            value = withContext(Dispatchers.Default) {
                try {
                    Result.success(decoder(json))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }
    }
    val failure = decoded?.exceptionOrNull()
    val unreadable = failure?.let { stringResource(Res.string.magpie_read_failed, it.message ?: it::class.simpleName.orEmpty()) }
    return MagpieLoad(
        value = decoded?.getOrNull(),
        // Until the new reply is decoded too.
        loading = raw.loading || (json != null && decoded == null),
        error = raw.error ?: unreadable,
        notes = raw.notes,
        fetchedAt = raw.fetchedAt,
        retry = { magpie.refresh(route, query) },
    )
}
