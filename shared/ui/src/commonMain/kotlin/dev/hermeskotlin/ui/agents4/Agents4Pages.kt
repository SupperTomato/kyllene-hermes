package dev.hermeskotlin.ui.agents4

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.ui.PlatformBackHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A page or question of round 4's bots-and-memory area, drawn over the app while it's open. */
sealed interface Agents4Page {
    /** Pause [bot] (or Resume it, when [resume]); [chatIds] are its chats' ids the app knows. */
    data class PauseBot(val bot: String, val label: String, val chatIds: Set<String>, val resume: Boolean) : Agents4Page

    /** Forget a topic across the bots' memories, from [profile]'s Memory page. */
    data class ForgetTopic(val gateway: GatewayUrl, val profile: String?) : Agents4Page

    /** What Hermes learned this week, in [profile]. */
    data class Learned(val gateway: GatewayUrl, val profile: String?) : Agents4Page

    /** Nous Portal: the gateway's Nous account and Hermes Cloud ([gateway] null while not connected). */
    data class Portal(val gateway: GatewayUrl?) : Agents4Page

    /** The gateway's Nous Portal hosted connectors; Back returns to the Portal page. */
    data class PortalConnectors(val gateway: GatewayUrl) : Agents4Page
}

/** Which of the area's pages is open, if any. The entries (a bot's menu, Memory, Skills) put one here; leaving clears it. */
object Agents4Pages {
    private val _open = MutableStateFlow<Agents4Page?>(null)
    val open: StateFlow<Agents4Page?> = _open.asStateFlow()

    fun open(page: Agents4Page) {
        _open.value = page
    }

    fun close() {
        _open.value = null
    }
}

/** The area's open page or question over everything (App.kt draws this after the screens); nothing while none is. */
@Composable
fun Agents4Overlay() {
    val page by Agents4Pages.open.collectAsState()
    // A question is a dialog of its own; a page covers the app.
    var asked by remember { mutableStateOf<Agents4Page.PauseBot?>(null) }
    (page as? Agents4Page.PauseBot)?.let { asked = it }
    // Once its fade has run, the closed question leaves composition rather than sit idle.
    LaunchedEffect(page) {
        if (page !is Agents4Page.PauseBot && asked != null) {
            kotlinx.coroutines.delay(400)
            asked = null
        }
    }
    asked?.let { ask -> BotPauseDialog(ask, visible = page == ask, onClose = Agents4Pages::close) }
    val full = page?.takeIf { it !is Agents4Page.PauseBot }
    AnimatedVisibility(full != null, enter = fadeIn(), exit = fadeOut()) {
        val shown = full ?: return@AnimatedVisibility
        val back = { if (shown is Agents4Page.PortalConnectors) Agents4Pages.open(Agents4Page.Portal(shown.gateway)) else Agents4Pages.close() }
        PlatformBackHandler(enabled = true) { back() }
        when (shown) {
            is Agents4Page.ForgetTopic -> ForgetTopicPage(shown.gateway, shown.profile, onBack = Agents4Pages::close)
            is Agents4Page.Learned -> LearnedThisWeekPage(shown.gateway, shown.profile, onBack = Agents4Pages::close)
            is Agents4Page.Portal -> PortalPage(shown.gateway, onBack = back)
            is Agents4Page.PortalConnectors -> PortalConnectorsPage(shown.gateway, onBack = back)
            is Agents4Page.PauseBot -> Unit
        }
    }
}
