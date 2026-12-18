package dev.hermeskotlin.ui.reach

import dev.hermeskotlin.designsystem.components.skyBackground

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The full-screen pages this area adds, opened from Settings, the help card or the chat. */
sealed interface ReachPage {
    /** Everything the phone needs, checked in one go. */
    data object Doctor : ReachPage

    /** What works on the gateway in use, and why not. */
    data object Capabilities : ReachPage

    /** [gateway]'s certificates, extra headers, proxy and wake-up (by its saved address). */
    data class Options(val gateway: String) : ReachPage

    /** Troubleshooting [gateway], opened at the step that failed. */
    data class Repair(val gateway: String) : ReachPage
}

object ReachPages {
    private val _open = MutableStateFlow<ReachPage?>(null)
    val open: StateFlow<ReachPage?> = _open.asStateFlow()

    fun show(page: ReachPage) {
        _open.value = page
    }

    fun close() {
        _open.value = null
    }
}

/**
 * Drawn once over the whole app (App.kt): the local-network permission's dialogs, its ask when the saved gateway's
 * connection was held back, and whichever page of this area is open.
 */
@Composable
fun ReachOverlay() {
    ReachLocalNetworkDialogs()
    ReachAskOnBlockedConnection()
    val page by ReachPages.open.collectAsState()
    AnimatedVisibility(page != null, enter = fadeIn(), exit = fadeOut()) {
        val shown = page ?: return@AnimatedVisibility
        PlatformBackHandler(enabled = true) { ReachPages.close() }
        when (shown) {
            ReachPage.Doctor -> ReachDoctorPage()
            ReachPage.Capabilities -> ReachCapabilitiesPage()
            is ReachPage.Options -> ReachOptionsPage(shown.gateway)
            is ReachPage.Repair -> ReachRepairPage(shown.gateway)
        }
    }
    // Ways in: a gateway's SSH or relay, the tailnet node, the SSH terminal (transport/Transports4Pages.kt).
    dev.hermeskotlin.ui.transport.Transports4Overlay()
}

/**
 * A page of this area: its title, Back, and its content scrolling under them. [edge] is how far the cards sit in from
 * the page's sides; 16dp puts them on the title's and subtitle's own edge.
 */
@Composable
internal fun ReachPageScaffold(title: String, subtitle: String? = null, edge: androidx.compose.ui.unit.Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().skyBackground().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            SubpageHeader(title, onBack = ReachPages::close, subtitle = subtitle)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = edge, end = edge, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                content = content,
            )
        }
    }
}

/** A titled group on a page. */
@Composable
internal fun ReachGroup(title: String, detail: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = Theme[typography][dev.hermeskotlin.designsystem.label],
            color = Theme[colors][dev.hermeskotlin.designsystem.textTertiary],
            modifier = Modifier.padding(start = 12.dp),
        )
        dev.hermeskotlin.designsystem.components.Surface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (detail != null) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                content()
            }
        }
    }
}
