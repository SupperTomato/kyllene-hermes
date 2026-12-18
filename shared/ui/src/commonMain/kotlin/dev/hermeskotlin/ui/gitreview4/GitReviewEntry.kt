package dev.hermeskotlin.ui.gitreview4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.gitreview4.GitReviewApi
import dev.hermeskotlin.core.gitreview4.GitReviewModel
import dev.hermeskotlin.core.gitreview4.gitReview4CoreModule
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.dsl.module
import org.koin.mp.KoinPlatform

/** Round 4's Git review: its core client; the sheet reads it through Koin. */
val gitReview4UiModule = module {
    includes(gitReview4CoreModule)
}

/** Whether the Git review sheet is open; the chat menu opens it. */
@Stable
internal class GitReviewPanel {
    var open by mutableStateOf(false)
}

@Composable
internal fun rememberGitReviewPanel(): GitReviewPanel = remember { GitReviewPanel() }

/** The app's Git client, where the app has one (a host test's partial graph has none). */
private fun gitReviewApiOrNull(): GitReviewApi? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GitReviewApi>() }.getOrNull()

/** The chat menu's row: Git review. [dismiss] closes the menu first. */
@Composable
internal fun GitReviewMenuAction(panel: GitReviewPanel, dismiss: () -> Unit) {
    remember { gitReviewApiOrNull() } ?: return
    SheetAction(
        stringResource(Res.string.port4_gitreview4_menu),
        Lucide.GitBranch,
        {
            dismiss()
            panel.open = true
        },
    )
}

/** The Git review sheet over the chat, for the chat's [gateway] and working [folder] (null: the chat has none). */
@Composable
internal fun GitReviewOverlay(panel: GitReviewPanel, gateway: GatewayUrl, folder: String?) {
    val api = remember { gitReviewApiOrNull() } ?: return
    val scope = rememberCoroutineScope()
    val model = remember(api) { GitReviewModel(api, scope) }
    // Read again each time the sheet opens, and when the chat (its gateway or folder) changes under it.
    LaunchedEffect(panel.open, gateway, folder) { if (panel.open) model.open(gateway, folder) }
    val uri = LocalUriHandler.current
    key(gateway, folder) {
        GitReviewSheet(
            visible = panel.open,
            model = model,
            onOpenUrl = { url ->
                if (url.startsWith("https://") || url.startsWith("http://")) runCatching { uri.openUri(url) }
            },
            onDismiss = { panel.open = false },
        )
    }
}
