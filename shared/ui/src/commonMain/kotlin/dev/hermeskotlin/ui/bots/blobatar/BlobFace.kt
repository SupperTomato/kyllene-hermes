package dev.hermeskotlin.ui.bots.blobatar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import dev.hermeskotlin.core.bots.Bot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/**
 * The profile names of bots with a turn running now, for their blob faces to look busy (a screen that knows provides
 * it, as the bots roster's `runningBots`); empty by default, which draws every face at rest.
 */
val LocalAppearance3WorkingBots = compositionLocalOf<Set<String>> { emptySet() }

/** How Desktop names a blob face in a bot's look (`ui_meta` shape): `blobatar[:seed[:kind]]`. */
internal data class Appearance3BlobShape(val seed: String, val kind: String?)

/** The ten silhouettes Desktop can pin, with the trait value at the middle of each band (avatar.tsx BLOB_KIND_TRAIT). */
private val BLOB_KIND_TRAIT = mapOf(
    "round" to 0.11, "organic" to 0.35, "boxy" to 0.54, "capsule" to 0.65, "nub" to 0.745,
    "cloud" to 0.825, "droplet" to 0.8875, "hexagon" to 0.9325, "sun" to 0.965, "triangle" to 0.99,
)

/**
 * The blob face [bot] wears, or null for a bot that keeps its plain shape. A look Desktop set to a blob face
 * (`blobatar`, `blobatar:<seed>`, `blobatar:<seed>:<kind>`, `blobatar::<kind>`) gives its seed and silhouette; a bot whose
 * look names no shape gets one from its name. A bot with a shape of its own (circle, squircle…) keeps it.
 */
internal fun appearance3BlobShape(bot: Bot): Appearance3BlobShape? {
    val shape = bot.meta.shape?.trim()
    if (shape.isNullOrEmpty()) return Appearance3BlobShape(bot.name.ifBlank { "agent" }, null)
    if (shape != "blobatar" && !shape.startsWith("blobatar:")) return null
    val parts = shape.split(':')
    val seed = parts.getOrNull(1).orEmpty().ifEmpty { bot.name.ifBlank { "agent" } }
    val kind = parts.getOrNull(2)?.takeIf { it in BLOB_KIND_TRAIT }
    return Appearance3BlobShape(seed, kind)
}

/**
 * A bot's blob face, drawn natively from its seed (hermes-bots' BlobatarAvatar): at rest it is still and costs nothing
 * after its first draw; while the bot is [working] it thinks, breathes and blinks on the one shared 15 fps clock
 * ([Appearance3FaceClock]), which stops when no working face is on screen.
 */
@Composable
internal fun Appearance3BlobFace(blob: Appearance3BlobShape, size: Dp, working: Boolean, modifier: Modifier = Modifier) {
    val options = remember(blob.kind) {
        blob.kind?.let { BlobatarOptions(traitOverrides = mapOf("shape" to fixedTrait(BLOB_KIND_TRAIT.getValue(it)))) } ?: BlobatarOptions()
    }
    val resolved = remember(blob.seed, options) { resolveBlobatar(blob.seed, options) }
    val tick = if (working) Appearance3FaceClock.rememberTick() else null
    val expression = if (working) BlobatarExpression.Thinking else BlobatarExpression.Idle
    Canvas(modifier.size(size)) {
        // Read only here, so a tick redraws this face alone.
        val frame = tick?.let { blobatarMotionFrame(blob.seed, it.value, BlobatarMotionMode.Ambient, expression) } ?: BlobatarMotionFrame()
        drawBlobatar(resolved, expression, frame)
    }
}

/**
 * The one shared face clock (hermes-bots' BotFaceClock): one loop ticking every 66 ms (15 fps) while at least one
 * animated face is composed, none otherwise. Main-thread only.
 */
internal object Appearance3FaceClock {
    const val INTERVAL_MS: Long = 66L

    private val start = TimeSource.Monotonic.markNow()
    private val _tick = MutableStateFlow(0L)
    val tick: StateFlow<Long> = _tick

    private var observers = 0
    private var loop: Job? = null
    private val scope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    /** How many faces hold the clock now (for tests). */
    val holders: Int get() = observers

    fun acquire() {
        observers += 1
        if (loop == null) {
            loop = scope.launch {
                while (isActive) {
                    delay(INTERVAL_MS)
                    _tick.value = start.elapsedNow().inWholeMilliseconds
                }
            }
        }
    }

    fun release() {
        observers = (observers - 1).coerceAtLeast(0)
        if (observers == 0) {
            loop?.cancel()
            loop = null
        }
    }

    @Composable
    fun rememberTick(): State<Long> {
        val state = tick.collectAsState()
        DisposableEffect(Unit) {
            acquire()
            onDispose { release() }
        }
        return state
    }
}
