package dev.hermeskotlin.ui.replycards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.replyformats.ReplyFormatSpec
import dev.hermeskotlin.core.replyformats.ReplyFormats
import dev.hermeskotlin.core.replyformats.ReplyFormatsPluginApi
import dev.hermeskotlin.core.replyformats.ReplyFormatsSync
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Keeps the user's reply formats (in [SettingsStore], per gateway and profile) and, after each change the user makes,
 * hands that profile's formats to the kyllene-reply-cards plugin so the agent knows them. The app draws them either
 * way; a gateway without the plugin is told nothing and the user is told so.
 */
internal class ReplyFormatKeeper(private val store: SettingsStore, private val api: ReplyFormatsPluginApi?) {

    fun approve(spec: ReplyFormatSpec, scope: CoroutineScope, report: (ReplyFormatsSync) -> Unit) {
        store.update { s -> s.copy(replies4 = s.replies4.copy(formats = ReplyFormats.approve(s.replies4.formats, spec))) }
        tell(spec.key, scope, report)
    }

    fun setEnabled(spec: ReplyFormatSpec, on: Boolean, scope: CoroutineScope, report: (ReplyFormatsSync) -> Unit) {
        store.update { s ->
            s.copy(replies4 = s.replies4.copy(formats = s.replies4.formats.map { if (it.id == spec.id && it.key == spec.key) it.copy(enabled = on) else it }))
        }
        tell(spec.key, scope, report)
    }

    fun remove(spec: ReplyFormatSpec, scope: CoroutineScope, report: (ReplyFormatsSync) -> Unit) {
        store.update { s -> s.copy(replies4 = s.replies4.copy(formats = s.replies4.formats.filterNot { it.id == spec.id && it.key == spec.key })) }
        tell(spec.key, scope, report)
    }

    /** A built-in format on or off, everywhere; each profile that has formats of its own hears of it on its next change. */
    fun setBuiltIn(id: String, on: Boolean) {
        store.update { s ->
            val off = s.replies4.disabledBuiltInFormats
            s.copy(replies4 = s.replies4.copy(disabledBuiltInFormats = if (on) off - id else (off + id).distinct()))
        }
    }

    /** Hands [key]'s formats (the built-in ones included) to the plugin; [report] hears how it went. */
    fun tell(key: String, scope: CoroutineScope, report: (ReplyFormatsSync) -> Unit) {
        val api = api ?: return
        val (gateway, profile) = ReplyFormats.splitKey(key)
        val url = runCatching { GatewayUrl.parse(gateway) }.getOrNull() ?: return
        val r4 = store.settings.value?.replies4 ?: return
        val formats = ReplyFormats.available(r4.formats, r4.disabledBuiltInFormats, key)
        scope.launch { report(runCatching { api.push(url, profile, formats) }.getOrElse { ReplyFormatsSync.Failed(dev.hermeskotlin.core.network.ApiResult.Failed(0, it.message ?: "")) }) }
    }
}

/** The app's keeper, or null without Koin (previews, tests), where formats can be seen but not approved. */
@Composable
internal fun rememberReplyFormatKeeper(): ReplyFormatKeeper? = remember {
    runCatching {
        org.koin.mp.KoinPlatform.getKoinOrNull()?.let { koin ->
            koin.getOrNull<SettingsStore>()?.let { ReplyFormatKeeper(it, koin.getOrNull<ReplyFormatsPluginApi>()) }
        }
    }.getOrNull()
}

/** What the user is told after a change: whether Hermes now knows the formats. */
@Immutable
internal class ReplyFormatSyncWords(private val sent: String, private val missing: String, private val failed: String) {
    fun say(result: ReplyFormatsSync): String = when (result) {
        is ReplyFormatsSync.Sent -> sent.replace("%1\$d", result.count.toString())
        ReplyFormatsSync.PluginMissing -> missing
        is ReplyFormatsSync.Failed -> failed
    }
}

@Composable
internal fun rememberReplyFormatSyncWords(): ReplyFormatSyncWords {
    // The count is put in when the result is known, so the placeholder is handed over as it is.
    val sent = stringResource(Res.string.replies4_format_sent, "%1\$d")
    val missing = stringResource(Res.string.replies4_format_plugin_missing)
    val failed = stringResource(Res.string.replies4_format_sync_failed)
    return remember(sent, missing, failed) { ReplyFormatSyncWords(sent, missing, failed) }
}
