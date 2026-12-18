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
import androidx.compose.foundation.layout.heightIn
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
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.LayoutDashboard
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCw
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.extractGenUiBoards
import dev.hermeskotlin.core.plugins.board
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.plugins.GenUiApi
import dev.hermeskotlin.core.plugins.GenUiPage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.ensureActive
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
        key(files.identity, files.cache, messageKey, boardId) { GenUiBoard(boardId, source, files.cache.genUi, messageKey) }
    }
}

/** A board's page in the chat's cache: by the reply it's under and the board shown (a linked one is its own). */
internal data class GenUiPreviewKey(val messageKey: String, val boardId: String)

/**
 * One board: its standalone page from the gateway, drawn in the widget sandbox, with Reload and its details (revision
 * Markdown to copy, the boards it links to). Opening a linked board shows it in the same card, with a way back.
 */
@Composable
internal fun GenUiBoard(
    boardId: String,
    source: GenUiBoardSource,
    cache: WidgetDocumentCache<GenUiPreviewKey, GenUiPage>,
    messageKey: String,
) {
    var active by remember { mutableStateOf(boardId) }
    var details by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val previewKey = GenUiPreviewKey(messageKey, active)
    val reloadLabel = stringResource(Res.string.port4_genui4_reload)
    val detailsLabel = stringResource(if (details) Res.string.chat_hide_details else Res.string.chat_show_details)
    GenUiBoardFrame(
        actions = {
            IconButton(Lucide.RotateCw, contentDescription = reloadLabel, onClick = {
                cache.remove(previewKey)
                reload++
            }, modifier = Modifier.size(GenUiHeaderButton), tint = Theme[colors][textTertiary], iconSize = 16.dp)
            IconButton(Lucide.History, contentDescription = detailsLabel, onClick = { details = !details },
                modifier = Modifier.size(GenUiHeaderButton), tint = Theme[colors][if (details) accentText else textTertiary], iconSize = 16.dp)
        },
    ) {
        if (active != boardId) {
            Box(Modifier.padding(start = 8.dp, top = 6.dp)) {
                Button(stringResource(Res.string.port4_genui4_original), { active = boardId }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.ArrowLeft)
            }
        }
        key(active) { GenUiPageCard(previewKey, source, cache, reload) }
        if (details) key(active, reload) {
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
            GenUiBoardDetails(active, source) { active = it }
        }
    }
}

/** The header's icon buttons: the touch size on a phone, the desktop's quieter size there. */
private val GenUiHeaderButton: androidx.compose.ui.unit.Dp
    @Composable get() = if (isDesktop) 32.dp else MinTouchTarget

/**
 * The page of the board at [previewKey]: from the cache when the chat already read it (scrolling back keeps its page
 * and its measured height), else from the gateway.
 */
@Composable
internal fun GenUiPageCard(
    previewKey: GenUiPreviewKey,
    source: GenUiBoardSource,
    cache: WidgetDocumentCache<GenUiPreviewKey, GenUiPage>,
    reload: Int,
) {
    var attempt by remember(reload) { mutableIntStateOf(0) }
    key(reload, attempt) {
        val cached = remember { cache[previewKey] }
        val page by produceState<GenUiPage?>(cached) {
            if (cached == null) {
                val loaded = withTimeoutOrNull(20_000) {
                    source.api.board(source.gateway, source.profile, previewKey.boardId)
                } ?: GenUiPage.TimedOut
                ensureActive()
                if (loaded is GenUiPage.Ready || loaded is GenUiPage.Text) cache.store(previewKey, loaded)
                value = loaded
            }
        }
        GenUiPageBody(page, previewKey, cache, onRetry = {
            cache.remove(previewKey)
            attempt++
        })
    }
}

/** The board's card: a glass frame like a file preview's, headed by what it is and its [actions]. */
@Composable
internal fun GenUiBoardFrame(actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(Modifier.widthIn(max = READING_WIDTH).fillMaxWidth().glass(shape)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp).heightIn(min = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnstyledIcon(Lucide.LayoutDashboard, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
            Text(
                stringResource(Res.string.port4_genui4_board), style = Theme[typography][caption], color = Theme[colors][textSecondary],
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            actions()
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
        content()
    }
}

/** What a board shows for [page]: a spinner while it loads, the page once it's here, or why not with a retry. */
@Composable
internal fun GenUiPageBody(
    page: GenUiPage?,
    previewKey: GenUiPreviewKey?,
    cache: WidgetDocumentCache<GenUiPreviewKey, GenUiPage>?,
    onRetry: () -> Unit,
) {
    val theme = rememberWidgetTheme()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        val restored = remember(width, theme) { previewKey?.let { cache?.height(it, width, theme) } }
        var height by remember(width, theme) { mutableStateOf(restored ?: (width * 0.625f).coerceIn(280.dp, 640.dp)) }
        var browserFailure by remember(page, theme) { mutableStateOf<String?>(null) }
        val problem = browserFailure ?: when (page) {
            GenUiPage.Missing -> stringResource(Res.string.port4_genui4_board_unavailable)
            GenUiPage.NotServed -> stringResource(Res.string.port4_genui4_not_served)
            GenUiPage.PluginMissing -> stringResource(Res.string.port4_genui4_plugin_missing)
            GenUiPage.SignInRequired -> stringResource(Res.string.app_session_expired)
            GenUiPage.TimedOut -> stringResource(Res.string.chat_widget_slow)
            GenUiPage.Failed -> stringResource(Res.string.chat_widget_not_loaded)
            is GenUiPage.Ready, is GenUiPage.Text, null -> null
        }
        when {
            problem != null -> GenUiBoardProblem(problem, onRetry, missing = page == GenUiPage.PluginMissing || page == GenUiPage.NotServed || page == GenUiPage.Missing)
            page is GenUiPage.Text -> GenUiBoardAsText(page)
            page is GenUiPage.Ready -> {
                val sizing = remember(page, theme, width) { WidgetHeightTracker() }
                WidgetWebView(
                    page.html, theme, "Hermes GenUI",
                    Modifier.fillMaxWidth().height(height),
                    onReport = { report ->
                        // A page drawn again from the cache keeps the height it had; it scrolls inside if it grows.
                        if (restored == null && report.contentHeight != null && report.viewportHeight != null) {
                            sizing.measuredHeight(report)?.let { height = it.dp.coerceIn(160.dp, 640.dp) }
                            if (previewKey != null) cache?.rememberHeight(previewKey, width, theme, height)
                        }
                    },
                    onFailure = { browserFailure = it },
                )
            }
            else -> Box(Modifier.fillMaxWidth().height(restored ?: 160.dp), contentAlignment = Alignment.Center) { Spinner() }
        }
    }
}

/** Why a board can't show, as a widget says it, with the whole line a retry. */
@Composable
internal fun GenUiBoardProblem(problem: String, onRetry: () -> Unit, missing: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().handCursor().clickable(onClick = onRetry).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Something missing says so with an info mark; a failed read shows the retry it offers.
        UnstyledIcon(if (missing) Lucide.Info else Lucide.RotateCw, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.padding(top = 2.dp).size(16.dp))
        Text(
            stringResource(if (isDesktop) Res.string.chat_widget_retry_click else Res.string.chat_widget_retry_tap, problem),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * A board as GenUI's text of it, where the gateway's GenUI doesn't send drawn pages yet (research note [173]): the
 * Markdown in the chat's own type, and a line saying why it isn't drawn.
 */
@Composable
internal fun GenUiBoardAsText(page: GenUiPage.Text) {
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MarkdownText(remember(page.markdown) { page.markdown })
        Text(
            stringResource(if (page.cut) Res.string.port4_genui4_as_text_cut else Res.string.port4_genui4_as_text),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}
