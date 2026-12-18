package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.LayoutDashboard
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.extractGenUiBoards
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.plugins.GenUiApi
import dev.hermeskotlin.core.plugins.GenUiPage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Where a bound chat's GenUI boards come from: its own gateway and profile, through the app's authenticated client. */
internal data class GenUiBoardSource(val api: GenUiApi, val gateway: GatewayUrl, val profile: String?)

/** The board source for a chat bound to [gateway] and [profile]; null where the app has no GenUI client (a partial test graph). */
internal fun genUiBoardSource(gateway: GatewayUrl, profile: String?): GenUiBoardSource? =
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GenUiApi>() }.getOrNull()?.let { GenUiBoardSource(it, gateway, profile) }

/** A reply's display text with its GenUI board tags taken out, and the boards to draw under it. */
internal data class GenUiReplyBoards(val text: String, val boards: List<String>)

/**
 * The reply's boards, when the chat can load them; otherwise the text as it was, tags and all. The parse runs on
 * every reply drawn, so an odd one leaves the text as written rather than breaking the chat.
 */
@Composable
internal fun rememberGenUiReplyBoards(text: String): GenUiReplyBoards {
    val on = LocalWidgetFiles.current?.genUi != null
    return remember(text, on) {
        val split = if (on) runCatching { extractGenUiBoards(text) }.getOrNull() else null
        if (split == null) GenUiReplyBoards(text, emptyList()) else GenUiReplyBoards(split.first, split.second)
    }
}

/** [text] as a part of a reply shows it: without the board tags a card under the reply draws. */
@Composable
internal fun genUiShownText(text: String): String = rememberGenUiReplyBoards(text).text

/** The reply's boards, once it has finished: a board's page is complete only when its turn is. */
@Composable
internal fun GenUiReplyBoardCards(boards: GenUiReplyBoards, messageKey: String, streaming: Boolean) {
    if (streaming || boards.boards.isEmpty()) return
    val files = LocalWidgetFiles.current ?: return
    val source = files.genUi ?: return
    boards.boards.forEach { boardId ->
        key(files.identity, files.cache, messageKey, boardId) { GenUiBoard(boardId, source) }
    }
}

/** One board: its standalone page from the gateway, drawn in the widget sandbox, with a retry when it can't be. */
@Composable
internal fun GenUiBoard(boardId: String, source: GenUiBoardSource) {
    var attempt by remember { mutableIntStateOf(0) }
    GenUiBoardFrame {
        key(attempt) {
            val page by produceState<GenUiPage?>(null) {
                value = withTimeoutOrNull(20_000) { source.api.page(source.gateway, source.profile, boardId) } ?: GenUiPage.TimedOut
            }
            GenUiPageBody(page, onRetry = { attempt++ })
        }
    }
}

/** The board's card: a glass frame like a file preview's, headed by what it is. */
@Composable
internal fun GenUiBoardFrame(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(Modifier.widthIn(max = READING_WIDTH).fillMaxWidth().glass(shape)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnstyledIcon(Lucide.LayoutDashboard, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
            Text(stringResource(Res.string.port4_genui4_board), style = Theme[typography][caption], color = Theme[colors][textSecondary])
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
        content()
    }
}

/** What a board shows for [page]: a spinner while it loads, the page once it's here, or why not with a retry. */
@Composable
internal fun GenUiPageBody(page: GenUiPage?, onRetry: () -> Unit) {
    val theme = rememberWidgetTheme()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        var browserFailure by remember(page, theme) { mutableStateOf<String?>(null) }
        val problem = browserFailure ?: when (page) {
            GenUiPage.Missing -> stringResource(Res.string.port4_genui4_board_unavailable)
            GenUiPage.SignInRequired -> stringResource(Res.string.app_session_expired)
            GenUiPage.TimedOut -> stringResource(Res.string.chat_widget_slow)
            GenUiPage.Failed -> stringResource(Res.string.chat_widget_not_loaded)
            is GenUiPage.Ready, null -> null
        }
        when {
            problem != null -> GenUiBoardProblem(problem, onRetry)
            page is GenUiPage.Ready -> {
                val sizing = remember(page, theme, width) { WidgetHeightTracker() }
                var height by remember(sizing) { mutableStateOf((width * 0.625f).coerceIn(280.dp, 640.dp)) }
                WidgetWebView(
                    page.html, theme, "Hermes GenUI",
                    Modifier.fillMaxWidth().height(height),
                    onReport = { report -> sizing.measuredHeight(report)?.let { height = it.dp.coerceIn(160.dp, 640.dp) } },
                    onFailure = { browserFailure = it },
                )
            }
            else -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { Spinner() }
        }
    }
}

/** Why a board can't show, as a widget says it, with the whole line a retry. */
@Composable
internal fun GenUiBoardProblem(problem: String, onRetry: () -> Unit) {
    Text(
        stringResource(if (isDesktop) Res.string.chat_widget_retry_click else Res.string.chat_widget_retry_tap, problem),
        style = Theme[typography][bodySmall],
        color = Theme[colors][textTertiary],
        modifier = Modifier.fillMaxWidth().handCursor().clickable(onClick = onRetry).padding(12.dp),
    )
}
