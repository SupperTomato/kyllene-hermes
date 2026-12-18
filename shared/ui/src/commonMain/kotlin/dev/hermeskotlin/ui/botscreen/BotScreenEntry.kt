package dev.hermeskotlin.ui.botscreen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import dev.hermeskotlin.core.botscreen.BotScreenAvailability
import dev.hermeskotlin.core.botscreen.BotScreenOffer
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Which bot's screen is open over the app, if any. The entries (a bot's long-press menu, the "is using its screen"
 * notice's Watch) put a target here; [BotScreenOverlay] draws it. Leaving clears it.
 */
object BotScreenOpener {
    private val _open = MutableStateFlow<BotScreenTarget?>(null)
    val open: StateFlow<BotScreenTarget?> = _open.asStateFlow()

    fun open(target: BotScreenTarget) {
        _open.value = target
    }

    fun close() {
        _open.value = null
    }
}

/** The bot's screen over everything while one is open (App.kt draws this after the screens). */
@Composable
fun BotScreenOverlay() {
    val target by BotScreenOpener.open.collectAsState()
    AnimatedVisibility(target != null, enter = fadeIn(), exit = fadeOut()) {
        val shown = target ?: return@AnimatedVisibility
        PlatformBackHandler(enabled = true) { BotScreenOpener.close() }
        BotScreenPane(shown, onClose = BotScreenOpener::close)
    }
}

/**
 * Whether the connected gateway offers a bot's screen (`display.*`), asked once per connection. False while unknown,
 * without Koin (previews, tests) and on a gateway that's too old: the entries then stay hidden, and Settings says
 * what's missing.
 */
@Composable
fun rememberBotScreenOffered(): Boolean {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val offer = remember(koin) { runCatching { koin?.getOrNull<BotScreenOffer>() }.getOrNull() }
    val connection = remember(koin) { runCatching { koin?.getOrNull<GatewayConnection>() }.getOrNull() }
    if (offer == null || connection == null) return false
    val state by connection.state.collectAsState()
    val client = (state as? ConnectionState.Connected)?.client
    val answer by produceState(BotScreenAvailability.Unknown, client) {
        value = if (client == null) BotScreenAvailability.Unknown else offer.check()
    }
    return answer == BotScreenAvailability.Offered
}

/** The target for [bot]: its profile, or null for the gateway's launch profile. */
fun botScreenTarget(bot: Bot): BotScreenTarget = BotScreenTarget(bot.name.takeUnless { bot.isDefault }, bot.label)

/** "Bot's screen" in a bot's long-press menu, where the gateway offers it (BotsRoster.kt). */
@Composable
internal fun rememberBotScreenMenuItem(bot: Bot): RowMenuItem? {
    val offered = rememberBotScreenOffered()
    val label = stringResource(Res.string.botscreen_menu)
    if (!offered) return null
    return RowMenuItem(label, Lucide.Monitor) { BotScreenOpener.open(botScreenTarget(bot)) }
}

/**
 * Watch on the "<bot> is using its browser / screen" notice (ScreenUseCapsule.kt), where the gateway offers a bot's
 * screen: a tap opens it. [bot] is the chat's profile (null: the launch profile), [label] its name.
 */
@Composable
internal fun BotScreenWatchButton(bot: String?, label: String, onOpened: () -> Unit) {
    if (!rememberBotScreenOffered()) return
    Button(
        stringResource(Res.string.botscreen_watch),
        onClick = {
            onOpened()
            BotScreenOpener.open(BotScreenTarget(bot, label))
        },
        variant = ButtonVariant.Ghost,
        size = ButtonSize.Small,
    )
}
