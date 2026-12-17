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
        val night = settings.bedsideDimAtNight && bedsideNight(time.hour)
        val working = chatState?.running == true
        KeepScreenOn(settings.bedsideKeepScreenOn)
        BedsideBrightness(night)
        PlatformBackHandler(enabled = true) { BedsideMode.close() }
        BedsideView(
            time = time,
            mood = when {
                working -> BedsideMood.Working
                night -> BedsideMood.Night
                else -> BedsideMood.Idle
            },
            dim = night,
            onTalk = sources?.second?.let { links ->
                {
                    BedsideMode.close()
                    links.follow(AppLink.VoiceChat)
                }
            },
            onClose = BedsideMode::close,
        )
    }
}

private val BEDSIDE_NO_CHAT = MutableStateFlow(null)
private const val BEDSIDE_TICK_MILLIS = 60_000L

/** Bedside mode's face, drawn from what it shows: for the app and for snapshots. */
@Composable
internal fun BedsideView(time: BedsideTime, mood: BedsideMood, dim: Boolean, onTalk: (() -> Unit)?, onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Every press stops here, never reaching the app beneath.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            Modifier.fillMaxSize().alpha(if (dim) BEDSIDE_DIM_ALPHA else 1f).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                time.clock,
                style = Theme[typography][body].copy(fontSize = 76.sp, fontWeight = FontWeight.Light, lineHeight = 84.sp),
                color = if (dim) BEDSIDE_NIGHT_TEXT else Color.White,
            )
            Text(time.date, style = Theme[typography][body].copy(fontSize = 18.sp), color = Color.White.copy(alpha = 0.6f))
            Spacer(Modifier.height(40.dp))
            val talk = stringResource(Res.string.port2_bedside_talk)
            BedsideOrb(
                mood,
                Modifier
                    .size(148.dp)
                    .then(
                        if (onTalk == null) Modifier
                        else Modifier.clickable(role = Role.Button, onClickLabel = talk, onClick = onTalk),
                    )
                    .semantics { contentDescription = talk },
            )
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(if (mood == BedsideMood.Working) Res.string.port2_bedside_working else Res.string.port2_bedside_tap),
                style = Theme[typography][bodySmall],
                color = Color.White.copy(alpha = 0.55f),
            )
        }
        val close = stringResource(Res.string.port2_bedside_close)
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(48.dp)
                .clickable(role = Role.Button, onClickLabel = close, onClick = onClose)
                .semantics { contentDescription = close },
            contentAlignment = Alignment.Center,
        ) {
            UnstyledIcon(Lucide.X, contentDescription = null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(20.dp))
        }
    }
}

/** At night everything is drawn this faint, on top of the window's own brightness going down. */
private const val BEDSIDE_DIM_ALPHA = 0.45f

/** The night clock's warm tint, easier on eyes that have adjusted to the dark. */
private val BEDSIDE_NIGHT_TEXT = Color(0xFFFFB4A0)

/**
 * Hermes as a glowing orb in the accent colour: it breathes slowly while idle (slower still at night), and a ring runs
 * round it while a reply is being worked on.
 */
@Composable
internal fun BedsideOrb(mood: BedsideMood, modifier: Modifier = Modifier) {
    val accentColor = Theme[colors][accent]
    val transition = rememberInfiniteTransition()
    val period = when (mood) {
        BedsideMood.Working -> 900
        BedsideMood.Idle -> 3_200
        BedsideMood.Night -> 5_200
    }
    val breath by transition.animateFloat(
        initialValue = 0.86f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(period, easing = FastOutSlowInEasing), RepeatMode.Reverse),
    )
    val turn by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1_400, easing = LinearEasing)),
    )
    Canvas(modifier) {
        val radius = size.minDimension / 2f
        val core = radius * 0.62f * breath
        drawCircle(
            Brush.radialGradient(
                listOf(accentColor.copy(alpha = 0.55f), accentColor.copy(alpha = 0.12f), Color.Transparent),
                center = center,
                radius = radius,
            ),
            radius = radius,
        )
        drawCircle(
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), accentColor), center = center - Offset(core * 0.25f, core * 0.3f), radius = core * 1.4f),
            radius = core,
        )
        if (mood == BedsideMood.Working) {
            val ring = radius * 0.82f
            drawArc(
                color = Color.White.copy(alpha = 0.7f),
                startAngle = turn,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = center - Offset(ring, ring),
                size = androidx.compose.ui.geometry.Size(ring * 2, ring * 2),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

