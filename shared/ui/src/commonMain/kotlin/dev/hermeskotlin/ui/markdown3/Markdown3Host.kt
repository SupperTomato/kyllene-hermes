package dev.hermeskotlin.ui.markdown3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.ReplyAutoLinkRule
import dev.hermeskotlin.designsystem.components.ReplyMarkdown
import dev.hermeskotlin.designsystem.components.ReplyMarkdownOptions
import dev.hermeskotlin.designsystem.components.ReplyMarkdownWords
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The reply passes' options from [settings] (Settings › Chat, Replies). */
@Composable
internal fun markdown3Options(settings: AppSettings): ReplyMarkdownOptions {
    val s = settings.markdown3
    return remember(s, settings.uiCards4.openUiCards) {
        ReplyMarkdownOptions(
            footnoteChips = s.footnoteChips,
            openUiDirectives = settings.uiCards4.openUiCards,
            obsidianLinks = s.obsidianLinks,
            obsidianVault = s.obsidianVault.trim(),
            autoLinkRules = s.autoLinkRules.map { ReplyAutoLinkRule(it.pattern, it.url) },
        )
    }
}

/** What the reply renderer says, in the app's language. */
@Composable
internal fun rememberMarkdown3Words(): ReplyMarkdownWords = ReplyMarkdownWords(
    note = stringResource(Res.string.markdown3_alert_note),
    tip = stringResource(Res.string.markdown3_alert_tip),
    important = stringResource(Res.string.markdown3_alert_important),
    warning = stringResource(Res.string.markdown3_alert_warning),
    caution = stringResource(Res.string.markdown3_alert_caution),
    source = stringResource(Res.string.markdown3_source),
    sources = stringResource(Res.string.markdown3_sources),
    linkAskTitle = stringResource(Res.string.markdown3_link_ask_title),
    linkAskDetail = stringResource(Res.string.markdown3_link_ask_detail),
    open = stringResource(Res.string.markdown3_open),
    cancel = stringResource(Res.string.markdown3_cancel),
    copyAddress = stringResource(Res.string.markdown3_copy_address),
    copyTable = stringResource(Res.string.markdown3_copy_table),
    copyTableTsv = stringResource(Res.string.markdown3_copy_table_tsv),
    expanded = stringResource(Res.string.markdown3_expanded),
    collapsed = stringResource(Res.string.markdown3_collapsed),
)

/**
 * Opens [uri] in the app that handles its scheme, if one does: false when none is installed. Android asks the package
 * manager; Linux asks `xdg-mime` for the scheme's handler before `xdg-open`.
 */
@Composable
internal expect fun rememberMarkdown3AppOpener(): (String) -> Boolean

/** A note the link router shows over everything: the app a link needs isn't installed. */
internal object Markdown3Notice {
    var missingApp by mutableStateOf<String?>(null)
}

/** Where a tapped `@session` reference goes: the chat, in the profile it names (Hermes's `default` is the launch one). */
internal fun markdown3SessionTarget(uri: String): Pair<String?, String>? {
    if (!uri.startsWith(ReplyMarkdown.SESSION)) return null
    val value = ReplyMarkdown.percentDecode(uri.removePrefix(ReplyMarkdown.SESSION))
    val (profile, id) = ReplyMarkdown.parseSessionRef(value) ?: return null
    return profile?.takeIf { !it.equals("default", ignoreCase = true) } to id
}

/**
 * Opens what a reply's own links name, on a tap only: an `@session` chat through [ChatLinks] (as a notification's
 * would), an Obsidian note in the Obsidian app, or a note that it isn't installed.
 */
@Composable
internal fun rememberMarkdown3LinkRouter(): (String) -> Unit {
    val opener = rememberMarkdown3AppOpener()
    return remember(opener) {
        { uri ->
            val session = markdown3SessionTarget(uri)
            when {
                session != null -> KoinPlatform.getKoinOrNull()?.getOrNull<ChatLinks>()?.open(session.second, title = null, profile = session.first)
                uri.startsWith(ReplyMarkdown.OBSIDIAN, ignoreCase = true) -> if (!opener(uri)) Markdown3Notice.missingApp = "Obsidian"
            }
        }
    }
}

/** The router's notes, over the screens (one line in App.kt). */
@Composable
internal fun Markdown3Notices() {
    val app = Markdown3Notice.missingApp
    Dialog(
        visible = app != null,
        onDismissRequest = { Markdown3Notice.missingApp = null },
        title = stringResource(Res.string.markdown3_app_missing_title, app.orEmpty()),
        message = stringResource(Res.string.markdown3_app_missing_detail, app.orEmpty()),
        actions = { Button(stringResource(Res.string.markdown3_ok), onClick = { Markdown3Notice.missingApp = null }) },
    )
}
