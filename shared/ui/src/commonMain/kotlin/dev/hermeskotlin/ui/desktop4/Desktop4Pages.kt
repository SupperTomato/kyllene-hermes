package dev.hermeskotlin.ui.desktop4

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Waypoints
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.components.skyBackground
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.LunaGroup
import dev.hermeskotlin.ui.settings.NavRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.stringResource

/** A page of desktop4's, for one gateway (its saved address). */
sealed interface Desktop4Page {
    val gateway: String

    data class Clipboard(override val gateway: String) : Desktop4Page
    data class Vault(override val gateway: String, val profile: String? = null) : Desktop4Page
}

/** Which of desktop4's pages is open over the app. */
object Desktop4Pages {
    private val _open = MutableStateFlow<Desktop4Page?>(null)
    val open: StateFlow<Desktop4Page?> = _open.asStateFlow()

    fun show(page: Desktop4Page) {
        _open.value = page
    }

    fun close() {
        _open.value = null
    }
}

/** Drawn once over the app (App.kt): whichever of desktop4's pages is open. */
@Composable
fun Desktop4Overlay() {
    val page by Desktop4Pages.open.collectAsState()
    AnimatedVisibility(page != null, enter = fadeIn(), exit = fadeOut()) {
        val shown = page ?: return@AnimatedVisibility
        PlatformBackHandler(enabled = true) { Desktop4Pages.close() }
        when (shown) {
            is Desktop4Page.Clipboard -> HostClipboardPage(shown.gateway)
            is Desktop4Page.Vault -> Vault4Page(shown.gateway, shown.profile)
        }
    }
}

/** Settings › Account: the gateway PC's clipboard and the notes vault on it. */
@Composable
fun Desktop4GatewaySection(gateway: SavedGateway?) {
    gateway ?: return
    LunaGroup(stringResource(Res.string.d4_section)) {
        NavRow(
            stringResource(Res.string.d4_clip_title),
            stringResource(Res.string.d4_clip_row_detail),
            Lucide.ClipboardPaste,
            onClick = { Desktop4Pages.show(Desktop4Page.Clipboard(gateway.url)) },
        )
        Divider()
        NavRow(
            stringResource(Res.string.d4_vault_title),
            stringResource(Res.string.d4_vault_row_detail),
            Lucide.Waypoints,
            onClick = { Desktop4Pages.show(Desktop4Page.Vault(gateway.url)) },
        )
    }
}

/** A page of this area: its title, Back, and its content (scrolling unless [scroll] is off). */
@Composable
internal fun Desktop4Scaffold(
    title: String,
    subtitle: String? = null,
    maxWidth: Dp = 640.dp,
    scroll: Boolean = true,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier.fillMaxSize().skyBackground().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = maxWidth).fillMaxSize()) {
            SubpageHeader(title, onBack = Desktop4Pages::close, subtitle = subtitle, actions = actions)
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 12.dp, end = 12.dp, bottom = if (scroll) 32.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
    }
}
