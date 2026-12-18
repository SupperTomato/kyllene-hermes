package dev.hermeskotlin.ui.bedside

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.KeepScreenOn
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/**
 * Bedside mode: a full-screen, always-on face for a phone on a stand or charger (a Flip half folded on the desk): a
 * big clock and date, and Hermes as an orb that breathes while idle and turns while a reply is being worked on. A tap
 * on the orb starts a voice chat. At night ([bedsideNight]) it dims, the window's brightness too where the platform
 * lets it; the screen stays on while it shows ([AppSettings.bedsideKeepScreenOn]).
 */
object BedsideMode {
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open.asStateFlow()

    fun show() {
        _open.value = true
    }

    fun close() {
        _open.value = false
    }
}

/** What the orb shows. */
enum class BedsideMood { Idle, Working, Night }

/** The local time as bedside mode shows it: the hour (0–23), the time and the date, in the device's own formats. */
data class BedsideTime(val hour: Int, val clock: String, val date: String)

expect fun bedsideTime(epochMillis: Long): BedsideTime

/** Turns the window's brightness down while [dim] (Android); nothing where the platform has no such control. */
@Composable
expect fun BedsideBrightness(dim: Boolean)

/** Night for bedside mode: from 22:00 to 07:00. */
fun bedsideNight(hour: Int): Boolean = hour >= BEDSIDE_NIGHT_FROM || hour < BEDSIDE_NIGHT_UNTIL

private const val BEDSIDE_NIGHT_FROM = 22
private const val BEDSIDE_NIGHT_UNTIL = 7

/** Bedside mode over the app while it's open; App.kt draws it last. */
@Composable
fun BedsideOverlay(settings: AppSettings) {
    val open by BedsideMode.open.collectAsState()
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        val sources = remember {
            runCatching {
                val koin = KoinPlatform.getKoinOrNull()
                koin?.getOrNull<ChatHost>() to koin?.getOrNull<ChatLinks>()
            }.getOrNull()
        }
        val session by (sources?.first?.session ?: BEDSIDE_NO_CHAT).collectAsState()
        val chatState = session?.state?.collectAsState()?.value
        var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
        LaunchedEffect(Unit) {
            while (true) {
                now = Clock.System.now().toEpochMilliseconds()
                // To the next minute's turn, so the clock changes with the minute.
                delay(BEDSIDE_TICK_MILLIS - now % BEDSIDE_TICK_MILLIS + 50)
            }
        }
        val time = remember(now / BEDSIDE_TICK_MILLIS) { bedsideTime(now) }
        // The desk screen (composer4/DeskScreen.kt): night follows the theme schedule; a tap at night lifts the dimming.
        val night = settings.bedsideDimAtNight && dev.hermeskotlin.ui.composer4.deskScreenNightNow(settings, now)
        val wake = dev.hermeskotlin.ui.composer4.rememberDeskWake()
        val dimNow = night && !wake.awake()
        val working = chatState?.running == true
        KeepScreenOn(settings.bedsideKeepScreenOn)
        BedsideBrightness(dimNow)
        PlatformBackHandler(enabled = true) { BedsideMode.close() }
        // Always the night sky, as calls are: a bright Dawn page has no place by a bed in the dark.
        val palette = dev.hermeskotlin.ui.rememberAppAccent(settings.accent)
        hermesTheme(palette)(dev.hermeskotlin.ui.darkStyleScheme(settings)) {
            CompositionLocalProvider(LocalAccentPalette provides palette) {
                BedsideView(
                    time = time,
                    mood = when {
                        working -> BedsideMood.Working
                        night -> BedsideMood.Night
                        else -> BedsideMood.Idle
                    },
                    dim = dimNow,
                    onTalk = sources?.second?.let { links ->
                        {
                            BedsideMode.close()
                            links.follow(AppLink.VoiceChat)
                        }
                    },
                    onClose = BedsideMode::close,
                    glance = dev.hermeskotlin.ui.composer4.deskGlanceShown(settings),
                    onWake = { wake.poke() },
                )
            }
        }
    }
}

private val BEDSIDE_NO_CHAT = MutableStateFlow(null)
private const val BEDSIDE_TICK_MILLIS = 60_000L

/**
 * Bedside mode's face, drawn from what it shows (for the app and for snapshots): a calm night clock on the sky, with
 * tonight's moon small and dim above it. The moon turns its gold arc while a reply is being worked on, and a tap on it
 * starts a voice chat. At night ([dim]) the stars go, everything is drawn fainter and the clock turns a warm gold.
 */
@Composable
internal fun BedsideView(
    time: BedsideTime,
    mood: BedsideMood,
    dim: Boolean,
    onTalk: (() -> Unit)?,
    onClose: () -> Unit,
    /** Hermes's glance under the clock (composer4/DeskScreen.kt); null: none. */
    glance: dev.hermeskotlin.core.composer4.DeskGlance? = null,
    /** A tap anywhere: at night it lifts the dimming for a while. */
    onWake: () -> Unit = {},
) {
    Box(
        Modifier
            .fillMaxSize()
            .skyBackground(stars = !dim)
            // Every press stops here, never reaching the app beneath.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onWake() }
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // A short window (the Flip's cover screen) gets a smaller moon and clock, so the glance and the hint still fit.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < BEDSIDE_COMPACT_HEIGHT
        Column(
            Modifier.fillMaxSize().alpha(if (dim) BEDSIDE_DIM_ALPHA else 1f).padding(if (compact) 16.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val talk = stringResource(Res.string.port2_bedside_talk)
            Box(
                Modifier
                    // Room round the moon for its glow, inside the touch target.
                    .size(if (compact) 76.dp else 132.dp)
                    .then(
                        if (onTalk == null) Modifier
                        else Modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = talk, onClick = onTalk),
                    )
                    .semantics { contentDescription = talk },
                contentAlignment = Alignment.Center,
            ) {
                // Dim: a quiet moon by the clock, never a lamp.
                MoonOrb(if (compact) 52.dp else 88.dp, if (mood == BedsideMood.Working) MoonOrbState.Thinking else MoonOrbState.Idle)
            }
            Spacer(Modifier.height(if (compact) 8.dp else 28.dp))
            Text(
                time.clock,
                style = Theme[typography][display].copy(
                    fontSize = if (compact) 54.sp else 76.sp,
                    lineHeight = if (compact) 58.sp else 82.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = if (dim) Theme[colors][accentText] else Theme[colors][text],
                maxLines = 1,
            )
            Text(
                time.date,
                style = Theme[typography][body].copy(fontSize = if (compact) 15.sp else 17.sp, lineHeight = if (compact) 20.sp else 24.sp),
                color = Theme[colors][textSecondary],
                modifier = Modifier.padding(top = if (compact) 2.dp else 4.dp),
            )
            dev.hermeskotlin.ui.composer4.DeskGlanceLines(glance, Modifier.padding(top = if (compact) 10.dp else 20.dp))
            Spacer(Modifier.height(if (compact) 14.dp else 36.dp))
            Text(
                stringResource(if (mood == BedsideMood.Working) Res.string.port2_bedside_working else Res.string.port2_bedside_tap),
                style = Theme[typography][if (compact) bodySmall else body],
                color = Theme[colors][textSecondary],
            )
        }
        }
        IconButton(
            Lucide.X,
            stringResource(Res.string.port2_bedside_close),
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            tint = Theme[colors][textTertiary],
        )
    }
}

/** At night everything is drawn this faint, on top of the window's own brightness going down. */
private const val BEDSIDE_DIM_ALPHA = 0.8f

/** Below this height bedside mode draws its compact face. */
private val BEDSIDE_COMPACT_HEIGHT = 480.dp
