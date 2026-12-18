package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import com.composables.icons.lucide.ArrowUp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Volume2
import com.composeunstyled.AnchorAlignment
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.Playground
import dev.hermeskotlin.core.magpie.PlaygroundChatModel
import dev.hermeskotlin.core.magpie.PlaygroundChatReply
import dev.hermeskotlin.core.magpie.PlaygroundReply
import dev.hermeskotlin.core.magpie.PlaygroundResult
import dev.hermeskotlin.core.magpie.PlaygroundSpeechReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.magpieErrors
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.strokeStrong
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** One run of the playground: the prompt, when, its output limit and each model's result. */
internal class MagpiePlaygroundRun(
    val id: Long,
    val atMs: Long,
    val prompt: String,
    val maxTokens: Int,
    val results: List<PlaygroundResult>,
)

/** The last voice preview: its audio and what it was. */
internal class MagpiePlaygroundClip(val model: String, val audio: ByteArray, val mime: String, val size: Long, val ms: Double?, val atMs: Long)

/**
 * What the playground holds while the app runs: the models picked, the prompt, the last runs and voice clip. Kept in
 * memory only, never saved, as the desktop page does.
 */
internal class MagpiePlaygroundState {
    var models by mutableStateOf<List<String>?>(null)
    val prompt = TextFieldState()
    val system = TextFieldState()
    var systemOpen by mutableStateOf(false)
    var maxTokens by mutableStateOf(400)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    val runs = mutableStateListOf<MagpiePlaygroundRun>()
    var earlierOpen by mutableStateOf(false)

    var speechModel by mutableStateOf<String?>(null)
    val voice = TextFieldState(Playground.VOICES.first())
    val speechText = TextFieldState()
    var speaking by mutableStateOf(false)
    var playing by mutableStateOf(false)
    var speechError by mutableStateOf<String?>(null)
    var clip by mutableStateOf<MagpiePlaygroundClip?>(null)
}

/** What the playground does outside itself: its two paid POSTs, playing audio, copying text. */
internal interface MagpiePlaygroundActions {
    suspend fun chat(body: JsonObject): ApiResult<JsonObject>
    suspend fun speech(body: JsonObject): ApiResult<JsonObject>
    suspend fun play(clip: MagpiePlaygroundClip)
    fun copy(value: String)
}

// For this app session only, like the desktop page's atoms.
private val playgroundSession = MagpiePlaygroundState()

private const val PLAYGROUND_RUNS_KEPT = 6

/** The Playground tab: one prompt to up to three models side by side, and a voice preview. Nothing runs without a tap. */
@Composable
internal fun MagpiePlaygroundTab() {
    val load = rememberMagpie(Playground.ROUTE) { it.decodeMagpie<PlaygroundReply>() }
    val magpie = LocalMagpie.current
    val player = koinInject<SpeechPlayer>()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val unavailable = stringResource(Res.string.magpie_load_failed)
    val actions = remember(magpie, player, clipboard) {
        object : MagpiePlaygroundActions {
            override suspend fun chat(body: JsonObject) = magpie?.post(Playground.CHAT_ROUTE, body) ?: ApiResult.Unavailable(unavailable)
            override suspend fun speech(body: JsonObject) = magpie?.post(Playground.SPEECH_ROUTE, body) ?: ApiResult.Unavailable(unavailable)
            override suspend fun play(clip: MagpiePlaygroundClip) = player.play(SpokenAudio(clip.audio, clip.mime))
            override fun copy(value: String) {
                scope.launch { clipboard.setClipEntry(plainTextClipEntry(value)) }
            }
        }
    }
    MagpieLoaded(load) { reply -> MagpiePlaygroundView(reply, playgroundSession, actions, notes = load.notes) }
}

/** The Playground drawn from a decoded [reply] and [state]; [actions] null draws it inert (previews, snapshots). */
@Composable
internal fun MagpiePlaygroundView(
    reply: PlaygroundReply,
    state: MagpiePlaygroundState,
    actions: MagpiePlaygroundActions? = null,
    notes: List<String> = emptyList(),
) {
    if (state.models == null && reply.chat.isNotEmpty()) state.models = Playground.defaultModels(reply)
    if (state.speechModel == null) state.speechModel = reply.speech.firstOrNull()?.id
    MagpieTabScroll {
        MagpieNotes(notes)
        Text(stringResource(Res.string.magpie_playground_intro), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        if (reply.chat.isEmpty()) {
            MagpieCard { MagpieEmpty(stringResource(Res.string.magpie_playground_no_chat)) }
        } else {
            PlaygroundCompare(reply, state, actions)
            PlaygroundRuns(state, actions)
        }
        PlaygroundVoice(reply, state, actions)
    }
}

@Composable
private fun playgroundSeconds(ms: Double?): String = ms?.let { magpieDuration(it) } ?: "—"

/** A run's cost, small ones to the cent's fraction ("$0.00099") so two cheap answers still compare. */
private fun playgroundCost(v: Double): String = when {
    v > 0 && v < 0.01 -> "$" + magpieFixed(v, 5).trimEnd('0')
    else -> magpieUsd(v)
}

/** "$0.15 in · $0.60 out per 1M" or that there's no price, and the context window. */
@Composable
private fun playgroundPriceLine(m: PlaygroundChatModel?): String = listOfNotNull(
    if (m?.priced == true) stringResource(Res.string.magpie_playground_price, playgroundPrice(m.priceIn), playgroundPrice(m.priceOut))
    else stringResource(Res.string.magpie_playground_no_price),
    m?.context?.let { stringResource(Res.string.magpie_playground_context, magpieCount(it)) },
).joinToString(" · ")

/** A per-1M price as listed: "$3", "$0.15", "$0.075". */
private fun playgroundPrice(v: Double?): String = when {
    v == null -> "0"
    v >= 1 && v == kotlin.math.floor(v) -> "$" + v.toLong()
    v >= 0.1 -> "$" + magpieFixed(v, 2).trimEnd('0').trimEnd('.')
    else -> "$" + magpieFixed(v, 4).trimEnd('0').trimEnd('.')
}

/** The form: models side by side, the system prompt, the prompt, the output limit and Run. */
@Composable
private fun PlaygroundCompare(reply: PlaygroundReply, state: MagpiePlaygroundState, actions: MagpiePlaygroundActions?) {
    val scope = rememberCoroutineScope()
    val models = state.models.orEmpty()
    val picked = models.filter { it.isNotBlank() }
    val promptText = state.prompt.text.toString()
    val systemText = state.system.text.toString()
    val estimate = Playground.estimate(picked.map { reply.model(it) }, promptText, systemText, state.maxTokens)
    val ready = picked.isNotEmpty() && promptText.isNotBlank() && !state.busy && actions != null
    val failed = stringResource(Res.string.magpie_playground_run_failed_fallback)
    var picking by remember { mutableStateOf<Int?>(null) }
    MagpieCard(title = stringResource(Res.string.magpie_playground_compare_title), subtitle = stringResource(Res.string.magpie_playground_compare_hint)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val slots = models.size + if (models.size < Playground.MAX_MODELS) 1 else 0
            val columns = (maxWidth / 220.dp).toInt().coerceIn(1, 3).coerceAtMost(slots.coerceAtLeast(1))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                (0 until slots).chunked(columns).forEach { row ->
                    PlaygroundEqualRow(columns, 10.dp, row.size) { cell, modifier ->
                        val i = row[cell]
                        if (i < models.size) {
                            PlaygroundPicker(
                                n = i + 1,
                                model = reply.model(models[i]),
                                id = models[i],
                                onPick = { picking = i },
                                onRemove = if (models.size > 1) ({ state.models = models.filterIndexed { j, _ -> j != i } }) else null,
                                modifier = modifier,
                            )
                        } else {
                            PlaygroundAdd(modifier) {
                                state.models = models + ""
                                picking = models.size
                            }
                        }
                    }
                }
            }
        }
        // The system prompt, folded until wanted.
        Row(
            Modifier.fillMaxWidth().clickable { state.systemOpen = !state.systemOpen }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UnstyledIcon(if (state.systemOpen) Lucide.ChevronDown else Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
            Text(stringResource(Res.string.magpie_playground_system), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
            Text(
                if (systemText.isNotBlank()) stringResource(Res.string.magpie_playground_characters, magpieCount(systemText.length)) else stringResource(Res.string.magpie_playground_system_hint),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (state.systemOpen) {
            TextField(state.system, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.magpie_playground_system_placeholder), singleLine = false, maxLines = 5)
        }
        val upTo = when {
            estimate.cost >= 0.01 -> magpieUsd(estimate.cost)
            estimate.cost > 0 -> "$0.01"
            else -> "$0"
        }
        val runWords = if (state.busy) stringResource(Res.string.magpie_playground_running)
        else stringResource(Res.string.magpie_playground_run, pluralStringResource(Res.plurals.magpie_playground_models_n, picked.size, picked.size), upTo)
        val run: () -> Unit = run@{
            if (!ready) return@run
            val body = Playground.chatBody(picked, promptText, systemText, state.maxTokens)
            state.busy = true
            state.error = null
            scope.launch {
                try {
                    when (val result = actions!!.chat(body)) {
                        is ApiResult.Success -> {
                            val chat = result.value.decodeMagpie<PlaygroundChatReply>()
                            val errors = result.value.magpieErrors
                            if (errors.isNotEmpty() && chat.results.isEmpty()) state.error = errors.joinToString(" · ")
                            else playgroundKeep(state, promptText, chat)
                        }
                        else -> state.error = result.errorMessage ?: failed
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    state.error = e.message ?: failed
                } finally {
                    state.busy = false
                }
            }
        }
        // The prompt as the chat's composer has it: the field, and a round send that turns gold once it can run.
        TextField(
            state.prompt,
            Modifier.fillMaxWidth().heightIn(min = 96.dp),
            label = stringResource(Res.string.magpie_playground_prompt),
            placeholder = stringResource(Res.string.magpie_playground_prompt_placeholder),
            singleLine = false,
            maxLines = 10,
            trailing = {
                if (state.busy) {
                    Box(Modifier.size(MinTouchTarget), contentAlignment = Alignment.Center) { Spinner() }
                } else {
                    IconButton(
                        Lucide.ArrowUp,
                        contentDescription = runWords,
                        onClick = run,
                        enabled = ready,
                        tint = if (ready) Theme[colors][onAccent] else Theme[colors][textTertiary],
                        containerColor = if (ready) Theme[colors][accent] else Theme[colors][surface3],
                    )
                }
            },
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.magpie_playground_max_output), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
            MagpieChoices(Playground.OUTPUT_LIMITS, state.maxTokens, { state.maxTokens = it }, { magpieCount(it) })
        }
        Text(
            if (picked.isEmpty()) stringResource(Res.string.magpie_playground_pick_one)
            else listOfNotNull(
                stringResource(Res.string.magpie_playground_estimate, magpieCount(estimate.tokensIn), magpieCount(state.maxTokens)),
                estimate.unknown.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_playground_unpriced, it, it) },
            ).joinToString(" · "),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        // The gold send is the primary action; this says what a run costs and runs it too.
        Button(
            runWords,
            onClick = run,
            modifier = Modifier.fillMaxWidth(),
            enabled = ready,
            loading = state.busy,
            leadingIcon = Lucide.Play,
            variant = ButtonVariant.Secondary,
        )
        state.error?.let { MagpieNotice(stringResource(Res.string.magpie_playground_run_failed, it), MagpieTone.Warn) }
    }
    picking?.let { slot ->
        PlaygroundPickSheet(
            reply = reply,
            current = models.getOrNull(slot),
            onPick = { id ->
                state.models = state.models.orEmpty().mapIndexed { j, m -> if (j == slot) id else m }
                picking = null
            },
            onDismiss = {
                // A slot added and left empty goes again.
                if (state.models.orEmpty().getOrNull(slot)?.isBlank() == true && state.models.orEmpty().size > 1) {
                    state.models = state.models.orEmpty().filterIndexed { j, _ -> j != slot }
                }
                picking = null
            },
        )
    }
}

@OptIn(ExperimentalTime::class)
private fun playgroundKeep(state: MagpiePlaygroundState, prompt: String, chat: PlaygroundChatReply) {
    val now = Clock.System.now().toEpochMilliseconds()
    state.runs.add(0, MagpiePlaygroundRun(now, now, prompt, chat.maxTokens.takeIf { it > 0 } ?: state.maxTokens, chat.results))
    while (state.runs.size > PLAYGROUND_RUNS_KEPT) state.runs.removeAt(state.runs.lastIndex)
}

/** One model slot: its name, id, price and context; a tap changes it. */
@Composable
private fun PlaygroundPicker(n: Int, model: PlaygroundChatModel?, id: String, onPick: () -> Unit, onRemove: (() -> Unit)?, modifier: Modifier) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        modifier.background(Theme[colors][well], shape).border(1.dp, Theme[colors][stroke], shape).clickable(onClick = onPick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.magpie_playground_model_n, n), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
            if (onRemove != null) {
                Text(
                    stringResource(Res.string.magpie_playground_remove),
                    style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                    color = MagpieTone.Accent.color(),
                    modifier = Modifier.clickable(onClick = onRemove).padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                )
            }
        }
        if (id.isBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                UnstyledIcon(Lucide.Search, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                Text(stringResource(Res.string.magpie_playground_choose), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
        } else {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(model?.label ?: id, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                    if (model != null && model.name.isNotBlank() && model.name != id) {
                        Text(id, style = Theme[typography][code].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                UnstyledIcon(Lucide.Pencil, contentDescription = stringResource(Res.string.magpie_playground_change), tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp).padding(top = 2.dp))
            }
            Text(playgroundPriceLine(model), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

/** The dashed slot that adds a model. */
@Composable
private fun PlaygroundAdd(modifier: Modifier, onClick: () -> Unit) {
    val ring = Theme[colors][strokeStrong]
    val radius = Theme[radii][radiusMedium]
    Row(
        modifier
            .heightIn(min = 64.dp)
            .drawBehind {
                drawRoundRect(
                    ring,
                    cornerRadius = CornerRadius(radius.toPx()),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .clickable(onClick = onClick)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Plus, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
        Text(stringResource(Res.string.magpie_playground_add), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
    }
}

/** A sheet to find a chat model by name or id. */
@Composable
private fun PlaygroundPickSheet(reply: PlaygroundReply, current: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val search = remember { TextFieldState() }
    val needle = search.text.toString()
    val hits = if (needle.isBlank()) reply.chat.take(30) else Playground.search(reply.chat, needle, limit = 40)
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.magpie_playground_pick_title), stringResource(Res.string.magpie_playground_pick_subtitle, magpieCount(reply.chat.size)))
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(search, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.magpie_playground_search), leadingIcon = Lucide.Search, clearable = true, autofocus = true)
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (hits.isEmpty()) MagpieEmpty(stringResource(Res.string.magpie_playground_no_match))
                hits.forEach { m ->
                    MagpieRow(
                        title = m.label,
                        detail = if (m.name.isNotBlank() && m.name != m.id) m.id else null,
                        value = if (m.priced) "${playgroundPrice(m.priceIn)} / ${playgroundPrice(m.priceOut)}" else "—",
                        tone = if (m.id == current) MagpieTone.Accent else MagpieTone.Neutral,
                        onClick = { onPick(m.id) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The last run's answers side by side, and the earlier runs folded. */
@OptIn(ExperimentalTime::class)
@Composable
private fun PlaygroundRuns(state: MagpiePlaygroundState, actions: MagpiePlaygroundActions?) {
    val last = state.runs.firstOrNull() ?: return
    val older = state.runs.drop(1)
    val best = Playground.best(last.results)
    val total = last.results.sumOf { it.cost ?: 0.0 }
    MagpieCard(
        title = stringResource(Res.string.magpie_playground_answers),
        subtitle = listOf(playgroundClock(last.atMs), pluralStringResource(Res.plurals.magpie_playground_models_n, last.results.size, last.results.size), stringResource(Res.string.magpie_playground_in_all, playgroundCost(total))).joinToString(" · "),
        trailing = {
            Text(
                stringResource(Res.string.magpie_playground_clear),
                style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                color = MagpieTone.Accent.color(),
                modifier = Modifier.clickable { state.runs.clear() }.padding(4.dp),
            )
        },
    ) {
        Text(
            "“" + (if (last.prompt.length > 160) last.prompt.take(160) + "…" else last.prompt) + "”",
            style = Theme[typography][caption],
            color = Theme[colors][textSecondary],
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = (maxWidth / 280.dp).toInt().coerceIn(1, 3).coerceAtMost(last.results.size.coerceAtLeast(1))
            // Each card's stats in one row of four when it's wide enough, else two by two.
            val statsPerRow = if ((maxWidth - 10.dp * (columns - 1)) / columns >= 300.dp) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                last.results.chunked(columns).forEach { row ->
                    PlaygroundEqualRow(columns, 10.dp, row.size) { i, modifier ->
                        val r = row[i]
                        PlaygroundResultCard(r, best.fastest == r.model, best.cheapest == r.model, last.maxTokens, statsPerRow, actions, modifier)
                    }
                }
            }
        }
        if (older.isNotEmpty()) {
            MagpieDivider()
            Row(
                Modifier.fillMaxWidth().clickable { state.earlierOpen = !state.earlierOpen }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UnstyledIcon(if (state.earlierOpen) Lucide.ChevronDown else Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                Text(stringResource(Res.string.magpie_playground_earlier, older.size), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                Text(stringResource(Res.string.magpie_playground_earlier_hint), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            if (state.earlierOpen) {
                older.forEach { run ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(playgroundClock(run.atMs), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                            Text(run.prompt.take(90), style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            run.results.forEach { r ->
                                MagpiePill(
                                    r.model.substringAfterLast('/') + " · " + if (r.ok) playgroundSeconds(r.ms) else stringResource(Res.string.magpie_playground_failed),
                                    if (r.ok) MagpieTone.Neutral else MagpieTone.Bad,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "14:05" for [ms], on the device's clock. */
private fun playgroundClock(ms: Long): String {
    val at = localMoment(ms)
    return at.hour.toString().padStart(2, '0') + ":" + at.minute.toString().padStart(2, '0')
}

/** One model's answer: flags, numbers, the text with Copy, or why there's none. */
@Composable
private fun PlaygroundResultCard(
    r: PlaygroundResult,
    fastest: Boolean,
    cheapest: Boolean,
    maxTokens: Int,
    statsPerRow: Int,
    actions: MagpiePlaygroundActions?,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        modifier
            .background(Theme[colors][well], shape)
            .border(1.dp, if (r.ok) Theme[colors][stroke] else Theme[colors][danger].copy(alpha = 0.45f), shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(r.model, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            if (fastest) MagpiePill(stringResource(Res.string.magpie_playground_fastest), MagpieTone.Good)
            if (cheapest) MagpiePill(stringResource(Res.string.magpie_playground_cheapest), MagpieTone.Good)
            if (!r.ok) MagpiePill(stringResource(Res.string.magpie_playground_failed), MagpieTone.Bad)
            else if (r.text.isBlank()) MagpiePill(stringResource(Res.string.magpie_playground_no_text), MagpieTone.Warn)
        }
        Text(
            when {
                !r.ok -> stringResource(Res.string.magpie_playground_gave_up, playgroundSeconds(r.ms))
                r.served.isNotBlank() && r.served != r.model -> stringResource(Res.string.magpie_playground_served_by, r.served)
                else -> stringResource(Res.string.magpie_playground_served_as_asked)
            },
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        if (r.ok) {
            val cells = listOf(
                stringResource(Res.string.magpie_playground_time) to playgroundSeconds(r.ms),
                stringResource(Res.string.magpie_playground_tokens) to "${magpieCount(r.tokensIn)} → ${magpieCount(r.tokensOut)}",
                stringResource(Res.string.magpie_playground_speed) to (r.tps?.let { stringResource(Res.string.magpie_playground_per_second, magpieFixed(it, 1)) } ?: "—"),
                stringResource(Res.string.magpie_playground_cost) to (r.cost?.let { playgroundCost(it) } ?: "—"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                cells.chunked(statsPerRow).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, value) ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary], maxLines = 1)
                                Text(value, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1)
                            }
                        }
                    }
                }
            }
            if (r.cached > 0) {
                Text(stringResource(Res.string.magpie_playground_cached, magpieCount(r.cached)), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
        when {
            r.answered -> {
                val inner = RoundedCornerShape(Theme[radii][radiusMedium])
                Column(Modifier.fillMaxWidth().glass(inner).padding(10.dp)) {
                    Box(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        SelectionContainer {
                            Text(r.text, style = Theme[typography][bodySmall], color = Theme[colors][text])
                        }
                    }
                    if (actions != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(
                                stringResource(Res.string.magpie_playground_copy),
                                onClick = { actions.copy(r.text) },
                                variant = ButtonVariant.Ghost,
                                size = ButtonSize.Small,
                                leadingIcon = Lucide.Copy,
                            )
                        }
                    }
                }
                if (r.cutOff) Text(stringResource(Res.string.magpie_playground_cut_off), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            r.ok -> MagpieNotice(
                when {
                    r.cutOff && r.reasoning -> stringResource(Res.string.magpie_playground_spent_thinking, magpieCount(maxTokens))
                    r.cutOff -> stringResource(Res.string.magpie_playground_spent, magpieCount(maxTokens))
                    else -> stringResource(Res.string.magpie_playground_no_text_detail)
                },
                MagpieTone.Warn,
            )
            else -> MagpieNotice(r.error.ifBlank { stringResource(Res.string.magpie_playground_no_reason) }, MagpieTone.Bad)
        }
    }
}

/** The voice preview: a speech model, a voice, a short text, Speak; the clip plays here. */
@Composable
private fun PlaygroundVoice(reply: PlaygroundReply, state: MagpiePlaygroundState, actions: MagpiePlaygroundActions?) {
    val scope = rememberCoroutineScope()
    val speech = reply.speech
    MagpieCard(title = stringResource(Res.string.magpie_playground_voice_title), subtitle = stringResource(Res.string.magpie_playground_voice_hint)) {
        if (speech.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_playground_no_speech))
            return@MagpieCard
        }
        val model = speech.firstOrNull { it.id == state.speechModel }
        val words = state.speechText.text.toString()
        val noAudio = stringResource(Res.string.magpie_playground_no_audio_fallback)
        val free = stringResource(Res.string.magpie_playground_free)
        var menu by remember { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.magpie_playground_speech_model), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
            DropdownMenu(
                expanded = menu,
                onExpandedChange = { menu = it },
                alignment = AnchorAlignment.Start,
                maxHeight = 360.dp,
                items = {
                    speech.forEach { s ->
                        MenuChoice(s.id + if (s.free) " · $free" else "", Lucide.AudioLines, selected = s.id == state.speechModel, onClick = { state.speechModel = s.id })
                    }
                },
            ) {
                val shape = RoundedCornerShape(Theme[radii][radiusMedium])
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).background(Theme[colors][well], shape).border(1.dp, Theme[colors][stroke], shape).clickable { menu = true }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        (model?.id ?: "—") + if (model?.free == true) " · $free" else "",
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextField(state.voice, Modifier.fillMaxWidth(), label = stringResource(Res.string.magpie_playground_voice), placeholder = Playground.VOICES.first())
            val voice = state.voice.text.toString()
            MagpieChoices(
                Playground.VOICES,
                voice,
                { state.voice.setTextAndPlaceCursorAtEnd(it) },
                { it },
                Modifier.horizontalScroll(rememberScrollState()),
            )
        }
        TextField(
            state.speechText,
            Modifier.fillMaxWidth(),
            label = stringResource(Res.string.magpie_playground_speak_text),
            placeholder = stringResource(Res.string.magpie_playground_speak_placeholder),
            singleLine = false,
            maxLines = 4,
            error = if (words.length > Playground.SPEECH_MAX) stringResource(Res.string.magpie_playground_too_long, Playground.SPEECH_MAX) else null,
        )
        Text(
            stringResource(Res.string.magpie_playground_speech_count, words.length, Playground.SPEECH_MAX) + " · " +
                stringResource(if (model?.free == true) Res.string.magpie_playground_free_provider else Res.string.magpie_playground_billed),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        val ready = model != null && words.isNotBlank() && words.length <= Playground.SPEECH_MAX && !state.speaking && actions != null
        Button(
            when {
                state.speaking -> stringResource(Res.string.magpie_playground_speaking)
                model?.free == true -> stringResource(Res.string.magpie_playground_speak_free)
                else -> stringResource(Res.string.magpie_playground_speak)
            },
            onClick = {
                if (!ready) return@Button
                val body = Playground.speechBody(model!!.id, state.voice.text.toString(), words)
                state.speaking = true
                state.speechError = null
                scope.launch {
                    try {
                        when (val result = actions!!.speech(body)) {
                            is ApiResult.Success -> {
                                val spoken = result.value.decodeMagpie<PlaygroundSpeechReply>()
                                val audio = spoken.audioBytes()
                                if (audio == null) {
                                    state.speechError = result.value.magpieErrors.joinToString(" · ").ifBlank { noAudio }
                                } else {
                                    val clip = MagpiePlaygroundClip(model.id, audio, spoken.mime, spoken.bytes.takeIf { it > 0 } ?: audio.size.toLong(), spoken.ms, playgroundNow())
                                    state.clip = clip
                                    playgroundPlay(state, actions, clip)
                                }
                            }
                            else -> state.speechError = result.errorMessage ?: noAudio
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        state.speechError = e.message ?: noAudio
                    } finally {
                        state.speaking = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = ready,
            loading = state.speaking,
            leadingIcon = Lucide.Volume2,
        )
        state.speechError?.let { MagpieNotice(stringResource(Res.string.magpie_playground_no_audio, it), MagpieTone.Warn) }
        state.clip?.let { clip ->
            val shape = RoundedCornerShape(Theme[radii][radiusMedium])
            Row(
                Modifier.fillMaxWidth().background(Theme[colors][well], shape).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    stringResource(if (state.playing) Res.string.magpie_playground_playing else Res.string.magpie_playground_play_again),
                    onClick = {
                        if (actions != null && !state.playing) scope.launch { playgroundPlay(state, actions, clip) }
                    },
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    enabled = actions != null,
                    leadingIcon = if (state.playing) Lucide.Square else Lucide.Play,
                )
                Text(
                    listOf(clip.model, playgroundSeconds(clip.ms), magpieBytes(clip.size)).joinToString(" · "),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalTime::class)
private fun playgroundNow(): Long = Clock.System.now().toEpochMilliseconds()

private suspend fun playgroundPlay(state: MagpiePlaygroundState, actions: MagpiePlaygroundActions, clip: MagpiePlaygroundClip) {
    state.playing = true
    try {
        actions.play(clip)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        state.speechError = e.message ?: e::class.simpleName.orEmpty()
    } finally {
        state.playing = false
    }
}

/**
 * [count] cells in a row of [columns] slots [gap] apart, all as tall as the tallest: each is composed once to
 * measure and once, stretched, to show, so a wrapping row of chips can't be under-measured.
 */
@Composable
private fun PlaygroundEqualRow(columns: Int, gap: Dp, count: Int, cell: @Composable (Int, Modifier) -> Unit) {
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gapPx = gap.roundToPx()
        val width = ((constraints.maxWidth - gapPx * (columns - 1)) / columns).coerceAtLeast(0)
        val natural = subcompose("measure") { repeat(count) { cell(it, Modifier) } }
            .map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
        val height = natural.maxOfOrNull { it.height } ?: 0
        val shown = subcompose("show") { repeat(count) { cell(it, Modifier.fillMaxHeight()) } }
            .map { it.measure(Constraints.fixed(width, height)) }
        layout(constraints.maxWidth, height) {
            shown.forEachIndexed { i, p -> p.placeRelative(i * (width + gapPx), 0) }
        }
    }
}
