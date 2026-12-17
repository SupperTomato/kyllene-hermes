package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Square
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.inbox.ReportChat
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.ReadAloudState
import dev.hermeskotlin.ui.voice.VoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/** An app object from Koin, or null where there is none (previews, tests without Koin). */
internal inline fun <reified T : Any> proactiveKoin(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

internal fun proactiveNow(): Long = Clock.System.now().toEpochMilliseconds()

/** A message's time as the material for a summary names it: `Mon 14:05`, or `Dec 3 14:05` when older than a week. */
internal fun proactiveStamp(epochSeconds: Double): String {
    val at = localMoment((epochSeconds * 1000).toLong())
    val now = localMoment(proactiveNow())
    val clock = "${at.hour.toString().padStart(2, '0')}:${at.minute.toString().padStart(2, '0')}"
    return if (now.epochDay - at.epochDay < 7) "${WEEKDAYS[at.dayOfWeek - 1]} $clock" else "${MONTHS[at.month - 1]} ${at.day} $clock"
}

/** Today, as the prompts say it to the model (in English, as the prompts are): `Thursday December 17, 2026`. */
internal fun proactiveToday(): String {
    val now = localMoment(proactiveNow())
    return "${LONG_WEEKDAYS[now.dayOfWeek - 1]} ${LONG_MONTHS[now.month - 1]} ${now.day}, ${now.year}"
}

private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val LONG_WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val LONG_MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

/** The chat on screen, as the recap needs it: provided by the chat screen. */
data class ProactiveChatRef(val gateway: GatewayUrl, val profile: String?, val bot: String?, val sessionId: String?)

/** The chat the chat screen shows; null outside one. */
val LocalProactiveChat = staticCompositionLocalOf<ProactiveChatRef?> { null }

/**
 * Reads summaries aloud through the app's own read-aloud path (the gateway's voice, the phone's when it can't), the
 * same one Read aloud under a reply takes; a small hook so the player itself can change underneath.
 */
internal class ProactiveReadAloud(private val voice: VoiceController?) {
    val reading: StateFlow<ReadAloudState> = voice?.reading ?: MutableStateFlow(ReadAloudState())

    fun speak(key: String, text: String, gateway: GatewayUrl, profile: String?) {
        voice?.readAloud(key, text, gateway, profile)
    }

    fun stop() {
        voice?.stopReading()
    }

    val available: Boolean get() = voice != null
}

@Composable
internal fun rememberProactiveReadAloud(): ProactiveReadAloud {
    val scope = rememberCoroutineScope()
    val reader = remember {
        val voice = runCatching {
            KoinPlatform.getKoinOrNull()?.let { koin ->
                VoiceController(koin.get(), koin.get(), koin.get(), scope, koin.get<CoroutineScope>(), deviceDictation = koin.getOrNull())
            }
        }.getOrNull()
        ProactiveReadAloud(voice)
    }
    DisposableEffect(reader) { onDispose { reader.stop() } }
    return reader
}

/** Play (or Stop while it reads) for a summary [key] with [text]. */
@Composable
internal fun ProactivePlayButton(reader: ProactiveReadAloud, key: String, text: String, gateway: GatewayUrl, profile: String?) {
    if (!reader.available) return
    val reading: State<ReadAloudState> = reader.reading.collectAsState()
    val playing = reading.value.key == key
    IconButton(
        if (playing) Lucide.Square else Lucide.Play,
        contentDescription = stringResource(if (playing) Res.string.proactive_stop_reading else Res.string.proactive_play),
        onClick = { if (playing) reader.stop() else reader.speak(key, text, gateway, profile) },
        iconSize = 18.dp,
    )
}

/**
 * Opens chats from the proactive pages: an existing one ([sessionId]) or a new one with a [draft], in [profile] (null
 * for the one the list shows).
 */
class ProactiveOpener(
    private val gateway: GatewayUrl,
    private val listProfile: String?,
    private val openSession: (SessionSummary) -> Unit,
    private val openReportChat: (ReportChat) -> Unit,
) {
    fun open(profile: String?, sessionId: String?, title: String, draft: ComposeDraft? = null) {
        if (sessionId != null && draft == null && (profile == null || profile == listProfile)) {
            openSession(SessionSummary(sessionId, title = title))
            return
        }
        openReportChat(ReportChat(gateway.value, profile ?: listProfile ?: DEFAULT_PROFILE, title, sessionId, draft))
    }

    private companion object {
        const val DEFAULT_PROFILE = "default"
    }
}

/** The app's settings store, where there is one. */
@Composable
internal fun rememberProactiveSettingsStore(): SettingsStore? = remember { proactiveKoin<SettingsStore>() }

@Composable
internal fun ProactiveRow(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

internal val ProactiveIcon = Modifier.size(16.dp)

/**
 * Follows a check-in or brief job this phone just made, with notifications, so its runs reach the Inbox and notify
 * (through the notification gate) when they speak up. Only where the phone's push is bound to [gateway]; elsewhere
 * (a desktop, or push not set up) the job's runs are in the gateway's Inbox as any job's are. Best effort.
 */
internal suspend fun proactiveFollow(gateway: GatewayUrl, jobId: String) {
    val api = proactiveKoin<dev.hermeskotlin.core.inbox.InboxApi>() ?: return
    val bound = proactiveKoin<dev.hermeskotlin.core.inbox.InboxStore>()?.bound
    if (bound != null && GatewayUrl.parseOrNull(bound)?.value != gateway.value) return
    runCatching {
        val now = api.following()
        if (now.of(jobId) == dev.hermeskotlin.core.inbox.Follow.Off) api.setFollowing(now.with(jobId, dev.hermeskotlin.core.inbox.Follow.Notify))
    }
}

/** Work that outlives the screen that started it (writing when a chat was last seen as it closes), on the app's scope. */
internal object ProactiveBackground {
    fun launch(block: suspend () -> Unit) {
        proactiveKoin<CoroutineScope>()?.launch { block() }
    }
}
