package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquareStack
import dev.hermeskotlin.core.uicards4.OpenUiApi
import dev.hermeskotlin.core.uicards4.OpenUiLang
import dev.hermeskotlin.core.uicards4.OpenUiLoad
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.ui.LocalAppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

internal val OpenUiFenceRenderer = ReplyFenceRenderer { fence ->
    if (fence.streaming) return@ReplyFenceRenderer null
    when (fence.language?.lowercase()) {
        "openui", "openui-lang" -> {
            val block = OpenUiLang.parse(fence.code) ?: return@ReplyFenceRenderer null
            val view: @Composable () -> Unit = {
                OpenUiFrame(block, fence.code, fence, OpenUiActions(openUiSender()))
            }
            view
        }
        "luna-openui-ref" -> {
            val id = fence.code.trim().takeIf { OpenUiLang.documentId.matches(it) } ?: return@ReplyFenceRenderer null
            val view: @Composable () -> Unit = {
                key(LocalOpenUiChat.current, id) { OpenUiReference(id, fence) }
            }
            view
        }
        else -> null
    }
}

internal val LocalOpenUiChat = staticCompositionLocalOf<OpenUiChat?> { null }

/** Keeps document state as reply rows come and go, scoped to the conversation on screen. */
internal class OpenUiChat(
    private val api: OpenUiApi,
    private val scope: CoroutineScope,
    private val gateway: GatewayUrl,
    private val profile: String?,
) {
    private val documents = mutableStateMapOf<String, OpenUiLoad>()
    private val loading = mutableStateMapOf<String, Unit>()
    private val failures = mutableStateMapOf<String, Boolean>()
    private val order = ArrayDeque<String>()

    fun document(id: String): OpenUiLoad? = documents[id]
    fun loading(id: String): Boolean = id in loading
    fun saveFailed(id: String): Boolean = failures[id] == true

    fun load(id: String) {
        if (id in loading) return
        loading[id] = Unit
        scope.launch {
            try {
                val result = api.load(gateway, profile, id)
                order.remove(id)
                order.addLast(id)
                if (order.size > 8) {
                    val oldest = order.removeFirst()
                    documents.remove(oldest)
                    failures.remove(oldest)
                }
                documents[id] = result
            } finally {
                loading.remove(id)
            }
        }
    }

    fun save(id: String, key: String, value: JsonElement) {
        val document = documents[id] as? OpenUiLoad.Ready ?: return
        documents[id] = document.copy(state = JsonObject(document.state + (key to value)))
        scope.launch { if (!api.save(gateway, profile, id, key, value)) failures[id] = true }
    }
}

@Composable
internal fun rememberOpenUiChat(gateway: GatewayUrl, profile: String?, session: String?): OpenUiChat? {
    if (!LocalAppSettings.current.uiCards4.openUiCards) return null
    val api = remember { KoinPlatform.getKoinOrNull()?.getOrNull<OpenUiApi>() } ?: return null
    return key(gateway, profile, session) {
        val scope = rememberCoroutineScope()
        remember(api) { OpenUiChat(api, scope, gateway, profile) }
    }
}

@Composable
private fun OpenUiReference(id: String, fence: ReplyFence) {
    val chat = LocalOpenUiChat.current
    val directive = "::openui{id=\"$id\"}"
    if (chat == null) {
        OpenUiText(directive)
        return
    }
    val loading = chat.loading(id)
    when (val loaded = chat.document(id)) {
        is OpenUiLoad.Ready -> key(id, loaded.source) {
            val actions = OpenUiActions(openUiSender(), loaded.state) { key, value -> chat.save(id, key, value) }
            OpenUiFrame(loaded.card, loaded.source, fence, actions)
            if (chat.saveFailed(id)) OpenUiCaption(stringResource(Res.string.uicards4_openui_state_failed))
        }
        is OpenUiLoad.Invalid -> ReplyCardsCodeBlock(loaded.source, "openui", fence.style)
        OpenUiLoad.Missing -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OpenUiText(directive)
            OpenUiCaption(stringResource(Res.string.uicards4_openui_missing))
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(stringResource(Res.string.uicards4_openui_load), { chat.load(id) },
                variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = !loading, loading = loading)
            if (loaded == OpenUiLoad.Failed) OpenUiCaption(stringResource(Res.string.uicards4_openui_failed))
        }
    }
}

@Composable
private fun openUiSender(): ((String) -> Unit)? = LocalReplyCardsHost.current?.takeUnless { it.running || it.questionOpen }?.send

@Composable
private fun OpenUiFrame(block: OpenUiLang.Value.Block, source: String, fence: ReplyFence, actions: OpenUiActions) {
    FenceCardFrame(stringResource(Res.string.uicards4_openui_title), Lucide.SquareStack, source, "openui", fence.style) {
        OpenUiView(block, actions)
    }
}
