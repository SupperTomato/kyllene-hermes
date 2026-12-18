package dev.hermeskotlin.ui.assistant

import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.MessageCircleOff
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.heading
import dev.hermeskotlin.ui.ReleaseFocusWhenKeyboardPutAway
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.LassoSelect
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.ScanText
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.TextInput
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.UnstyledTextField
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.LocalAccentPalette
import dev.hermeskotlin.designsystem.PureBlack
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.LocalCodeWrap
import dev.hermeskotlin.designsystem.components.LocalGlow
import dev.hermeskotlin.designsystem.components.glow
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.halo
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.onUserBubble
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.radiusXLarge
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.userBubble
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import dev.hermeskotlin.ui.chat.AppMark
import dev.hermeskotlin.ui.chat.BarButton
import dev.hermeskotlin.ui.chat.BarStatus
import dev.hermeskotlin.ui.chat.ComposerButton
import dev.hermeskotlin.ui.chat.ContinueLists
import dev.hermeskotlin.designsystem.components.commitComposingOnEnter
import dev.hermeskotlin.ui.chat.DictationButton
import dev.hermeskotlin.ui.chat.DockShadow
import dev.hermeskotlin.ui.chat.InputRequestPanel
import dev.hermeskotlin.ui.KeepScreenOn
import dev.hermeskotlin.ui.chat.ProvideReplySpeaker
import dev.hermeskotlin.ui.chat.ReplyHeader
import dev.hermeskotlin.ui.chat.SendButton
import dev.hermeskotlin.ui.chat.SendIcon
import dev.hermeskotlin.ui.chat.SentAttachments
import dev.hermeskotlin.ui.chat.StatusLine
import dev.hermeskotlin.ui.chat.StatusTone
import dev.hermeskotlin.ui.chat.bubbleGlow
import dev.hermeskotlin.ui.chat.chatStatus
import dev.hermeskotlin.ui.chat.connectionLabel
import dev.hermeskotlin.ui.chat.currentAction
import dev.hermeskotlin.ui.chat.rememberImageBitmap
import dev.hermeskotlin.ui.chat.userBubbleShape
import dev.hermeskotlin.ui.components.ProvideAppWords
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.briefError
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import org.koin.compose.koinInject

/**
 * The assistant panel, drawn over whatever app was in front: a card at the bottom with the chat so far,
 * the screen it will ask about, and a composer. Tapping above the card closes it, as with any assistant.
 * Themed like the app, since it is Luna, whatever the app behind looks like.
 */
@Composable
fun AssistantPanel(
    model: AssistantPanelModel,
    /** Whether the app may record; without it the microphone asks first ([onAllowMicrophone]). */
    microphoneAllowed: Boolean,
    onOpenLuna: (storedSessionId: String?) -> Unit,
    onAllowMicrophone: () -> Unit,
    /** The system's assistant settings, where the screen is shared with the assistant or not. */
    onOpenScreenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val settings = koinInject<SettingsStore>().settings.collectAsState().value ?: return
    val dark = when (settings.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val scheme = when {
        !dark -> dev.hermeskotlin.ui.lunaLightScheme(settings)
        else -> dev.hermeskotlin.ui.darkStyleScheme(settings)
    }
    val density = LocalDensity.current
    val palette = dev.hermeskotlin.ui.rememberAppAccent(settings.accent)
    hermesTheme(palette)(scheme) {
        CompositionLocalProvider(
            LocalAccentPalette provides palette,
            LocalAppSettings provides settings,
            LocalCodeWrap provides settings.wrapCode,
            LocalGlow provides settings.glow,
            LocalDensity provides Density(density.density, density.fontScale * settings.textSize.scale),
        ) {
            ProvideAppWords { Panel(model, microphoneAllowed, onOpenLuna, onAllowMicrophone, onOpenScreenSettings, onClose) }
        }
    }
}

/** The panel inside the app's theme: the backdrop, and the card or the circle to search. */
@Composable
private fun Panel(
    model: AssistantPanelModel,
    microphoneAllowed: Boolean,
    onOpenLuna: (storedSessionId: String?) -> Unit,
    onAllowMicrophone: () -> Unit,
    onOpenScreenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    // Each call-up comes in again: the card rises and bounces, the backdrop dims in (AssistantEntrance).
    val shows by model.shows.collectAsState()
    val entrance = rememberAssistantEntrance(shows)
    AssistantBackdrop(onClose, dim = entrance.dim.value) {
        val circling by model.circling.collectAsState()
        if (circling) {
            val screen by model.screen.collectAsState()
            CircleOverlay(screen, onCircled = model::circled, onCancel = model::cancelCircling)
            MessengerEdge(model, Modifier.fillMaxSize())
        } else {
            MessengerEdge(model, Modifier.fillMaxSize())
            Box(Modifier.assistantCardEntrance(entrance)) {
                Card(model, microphoneAllowed, onOpenLuna, onAllowMicrophone, onOpenScreenSettings, onClose)
            }
        }
    }
}

/** The veiled screen behind the card, which closes the panel when tapped; [dim] fades it in. */
@Composable
internal fun AssistantBackdrop(onClose: () -> Unit, dim: Float = 1f, content: @Composable () -> Unit) {
    // Luna's scrim: Night's dark veil, Dawn's light frosted one, never a brown dim.
    val veil = Theme[colors][scrim]
    Box(
        Modifier
            .fillMaxSize()
            .background(veil.copy(alpha = veil.alpha * dim.coerceIn(0f, 1f)))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) { content() }
}

/** What the card shows, read off [AssistantPanelModel]; previews draw it from samples. */
internal data class AssistantCardState(
    val phase: AssistantPhase,
    val chat: ChatState = ChatState(),
    val connected: Boolean = false,
    /** What the status line says while the link is down. */
    val linkLabel: String = "",
    val screen: ScreenCapture = ScreenCapture(),
    val includeScreen: Boolean = false,
    val circled: ScreenContext? = null,
    val dictation: DictationState = DictationState(),
    /** What an instant phone command just did, instead of a question to Hermes. */
    val instantNote: String? = null,
    /** The answer is being read aloud: the moon glows with it. */
    val speaking: Boolean = false,
    /** The chat picked for the assistant is gone: said, and nothing is sent ([AssistantPanelModel.targetUnavailable]). */
    val targetUnavailable: Boolean = false,
    /** The screen is offered with this question: the call-up's first ([AssistantPanelModel.screenOffered]). */
    val screenOffered: Boolean = true,
)

/**
 * Over the lock screen, Android puts the screen out five seconds after the key press, and the panel with it: what was
 * being said is lost. The screen stays on while the panel listens, while a question is on its way ([sending], which
 * covers the wait for a picture and for the gateway to take the prompt), and while the answer is being written. It
 * goes back to the normal timeout while the turn waits on the person (an approval or a question), and when the
 * connection is gone, which can leave a turn marked running.
 */
internal fun holdsScreen(listening: Boolean, sending: Boolean, chat: ChatState, connection: ConnectionState): Boolean =
    listening || connection is ConnectionState.Connected && (sending || chat.running && chat.inputRequests.isEmpty())

/** What the card does: [AssistantPanelModel]'s calls, or nothing in a preview. */
internal interface AssistantActions {
    val composer: TextFieldState
    fun send()
    fun stop()
    fun answer(request: InputRequest, result: JsonObject)
    fun toggleDictation()
    fun setIncludeScreen(include: Boolean)
    fun startCircling()
    fun dropCircled()
}

@Composable
private fun Card(
    model: AssistantPanelModel,
    microphoneAllowed: Boolean,
    onOpenLuna: (String?) -> Unit,
    onAllowMicrophone: () -> Unit,
    onOpenScreenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val phase by model.phase.collectAsState()
    val session by model.session.collectAsState()
    val chat by (session?.state ?: remember { emptyFlow() }).collectAsState(ChatState())
    val connection by model.connectionState.collectAsState()
    val screen by model.screen.collectAsState()
    val includeScreen by model.includeScreen.collectAsState()
    val circled by model.circledPart.collectAsState()
    val dictation by model.voice.dictation.collectAsState()
    val shows by model.shows.collectAsState()
    val speaker by model.speaker.collectAsState()
    val sending by model.sending.collectAsState()
    val reading by model.voice.reading.collectAsState()
    val answerPending by model.answerPending.collectAsState()
    val instantNote by model.instantNote.collectAsState()
    val targetUnavailable by model.targetUnavailable.collectAsState()
    val screenOffered by model.screenOffered.collectAsState()
    // Also while a spoken question's answer is on its way or read aloud. An approval or a question asked on the way
    // ends the wait for the answer, so it lets the screen time out here too. Paused for a minute, the reading may wait
    // for good, so the screen goes dark as usual, as in the chat; a moment of other audio pausing it doesn't.
    val pausedForGood by produceState(false, reading.paused) {
        value = false
        if (reading.paused) {
            delay(60_000)
            value = true
        }
    }
    KeepScreenOn(holdsScreen(dictation.active, sending > 0, chat, connection) || answerPending || reading.key != null && !pausedForGood)

    // Calling the assistant up is asking to talk: listen straight away, on every call-up, when the app may; in a chat
    // picked for the assistant too. Once the panel is ready on a chat that's there and the last call-up's recognizer
    // has let go, which can come after this call-up is drawn (upstream #418).
    LaunchedEffect(model, shows, microphoneAllowed) {
        if (!microphoneAllowed) return@LaunchedEffect
        model.awaitListenReady()
        if (model.listenStillWanted(shows) && model.claimListening(shows)) model.toggleDictation()
    }
    val actions = remember(model) {
        object : AssistantActions {
            override val composer get() = model.composer
            override fun send() = model.send()
            override fun stop() = model.stop()
            override fun answer(request: InputRequest, result: JsonObject) = model.answer(request, result)
            override fun toggleDictation() = model.toggleDictation()
            override fun setIncludeScreen(include: Boolean) = model.setIncludeScreen(include)
            override fun startCircling() = model.startCircling()
            override fun dropCircled() = model.dropCircled()
        }
    }
    // The bot answering, named above its replies; null leaves them to the mark and "Hermes".
    ProvideReplySpeaker(speaker) {
        AssistantCard(
            state = AssistantCardState(
                phase, chat, connection is ConnectionState.Connected, connectionLabel(connection), screen, includeScreen, circled, dictation,
                instantNote = instantNote,
                speaking = reading.key != null && !reading.paused,
                targetUnavailable = targetUnavailable,
                screenOffered = screenOffered,
            ),
            actions = actions,
            microphoneAllowed = microphoneAllowed,
            onOpenLuna = { onOpenLuna(model.storedSessionId()) },
            onSignIn = { onOpenLuna(null) },
            // Luna opens on the settings page where the assistant's chat is picked (Shortcuts › Digital assistant chat).
            onChooseChat = {
                dev.hermeskotlin.ui.settings.LunaSettingsLinks.open(dev.hermeskotlin.ui.settings.LunaSettingsPage.Shortcuts)
                onOpenLuna(null)
            },
            onAllowMicrophone = onAllowMicrophone,
            onOpenScreenSettings = onOpenScreenSettings,
            onClose = onClose,
        )
    }
}

/**
 * The card itself, a small chat page on Luna's floating sheet glass: a grabber, the moon with "Luna" and its status
 * line, replies under the Hermes header, and the chat's composer as a glass capsule at the bottom. Before the first
 * question, the moon sits large in the middle, listening or waiting.
 */
@Composable
internal fun AssistantCard(
    state: AssistantCardState,
    actions: AssistantActions,
    microphoneAllowed: Boolean,
    onOpenLuna: () -> Unit,
    onSignIn: () -> Unit,
    onAllowMicrophone: () -> Unit,
    onOpenScreenSettings: () -> Unit,
    onClose: () -> Unit,
    /** The picked chat is gone: opens Luna where another is picked. */
    onChooseChat: () -> Unit = onSignIn,
) {
    // A sheet floating 8dp in from the edges, at the sheets' radius, as Luna's bottom sheets are.
    val shape = RoundedCornerShape(Theme[radii][radiusSheet])
    BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).imePadding(), contentAlignment = Alignment.BottomCenter) {
        // On the cover screen, the recovery button needs room above the composer.
        val maxCard = maxHeight * if (state.targetUnavailable && maxHeight < 420.dp) 0.88f else 0.75f
        Column(
            Modifier
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .heightIn(max = maxCard)
                .glass(shape, Theme[colors][surfaceElevated], floating = true)
                // The card itself doesn't close the panel.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
        ) {
            // The sheet's grabber: drawn only, the panel closes with a tap above it or Back.
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp).size(width = 40.dp, height = 4.dp)
                    .clip(CircleShape).background(Theme[colors][strokeStrong]),
            )
            val connected = state.connected
            Header(
                // The rings belong to the big moon; at 34dp they'd crowd the sheet's edge.
                moon = assistantMoonState(state).let { if (it is MoonOrbState.Listening) MoonOrbState.Full else it },
                status = when (state.phase) {
                    AssistantPhase.Loading -> null
                    AssistantPhase.SignedOut -> BarStatus(stringResource(Res.string.assistant_not_signed_in), StatusTone.Neutral)
                    AssistantPhase.Ready -> chatStatus(state.chat, connected, state.linkLabel, place = null)
                },
                // A question from Hermes takes the composer's place, and circling with it; the bar keeps it then.
                onCircle = actions::startCircling.takeIf {
                    state.phase == AssistantPhase.Ready && state.chat.inputRequests.isNotEmpty() && state.screen.screenshot != null
                },
                onOpenLuna = onOpenLuna,
                onClose = onClose,
            )
            when (state.phase) {
                AssistantPhase.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    // A call-up reads the saved pick, which takes a moment: the spinner only for a wait long enough to see.
                    val shown by produceState(false) {
                        delay(SPINNER_DELAY_MS)
                        value = true
                    }
                    Box(Modifier.alpha(if (shown) 1f else 0f)) { Spinner() }
                }
                AssistantPhase.SignedOut -> SignedOut(onSignIn)
                AssistantPhase.Ready -> Ready(state, actions, connected, microphoneAllowed, onAllowMicrophone, onOpenScreenSettings, onChooseChat)
            }
        }
    }
}

/** The chat's top bar in small: the moon, "Luna" in Sora over its status line, and Circle, Open and Close. */
@Composable
private fun Header(moon: MoonOrbState, status: BarStatus?, onCircle: (() -> Unit)?, onOpenLuna: () -> Unit, onClose: () -> Unit) {
    Row(
        // The moon on the card's one left edge, with the replies and the composer's frame under it.
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MoonOrb(34.dp, moon)
        Column(Modifier.weight(1f)) {
            Text(
                "Luna",
                style = Theme[typography][heading],
                color = Theme[colors][textColor],
                maxLines = 1,
            )
            if (status != null && status.text.isNotBlank()) StatusLine(status)
        }
        onCircle?.let { IconButton(Lucide.LassoSelect, stringResource(Res.string.assistant_circle_part), onClick = it) }
        IconButton(Lucide.Maximize2, stringResource(Res.string.assistant_open_in_app), onClick = onOpenLuna)
        IconButton(Lucide.X, stringResource(Res.string.assistant_close), onClick = onClose)
    }
}

/** The header's moon: listening with the microphone, glowing while the answer is read, the arc while Hermes works. */
internal fun assistantMoonState(state: AssistantCardState): MoonOrbState = when {
    state.dictation.recording -> MoonOrbState.Listening(dev.hermeskotlin.ui.voice.lunaVoiceLevel(state.dictation.level))
    state.speaking -> MoonOrbState.Speaking(0.6f)
    state.dictation.transcribing || state.chat.running || state.phase == AssistantPhase.Loading -> MoonOrbState.Thinking
    else -> MoonOrbState.Idle
}

/**
 * Before the first question: the moon large in the middle and what it's doing, "Listening…" while the microphone
 * is open, else what can be asked.
 */
@Composable
private fun AssistantHero(state: AssistantCardState) {
    val listening = state.dictation.recording
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 18.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Room round the moon for its rings.
        Box(Modifier.padding(26.dp), contentAlignment = Alignment.Center) {
            MoonOrb(
                76.dp,
                if (listening) MoonOrbState.Listening(dev.hermeskotlin.ui.voice.lunaVoiceLevel(state.dictation.level)) else assistantMoonState(state),
                phase = if (listening) MoonPhase.Full else null,
            )
        }
        Text(
            stringResource(
                when {
                    listening -> Res.string.luna_voice_assistant_listening
                    state.dictation.transcribing -> Res.string.assistant_transcribing
                    else -> Res.string.luna_voice_assistant_hint
                },
            ),
            style = if (listening) Theme[typography][heading] else Theme[typography][bodySmall],
            color = if (listening) Theme[colors][textColor] else Theme[colors][textSecondary],
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SignedOut(onOpenLuna: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            stringResource(Res.string.assistant_sign_in),
            style = Theme[typography][body],
            color = Theme[colors][textSecondary],
        )
        Button(stringResource(Res.string.assistant_open_app), onClick = onOpenLuna, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ColumnScope.Ready(
    state: AssistantCardState,
    actions: AssistantActions,
    connected: Boolean,
    microphoneAllowed: Boolean,
    onAllowMicrophone: () -> Unit,
    onOpenScreenSettings: () -> Unit,
    onChooseChat: () -> Unit,
) {
    val chat = state.chat
    val messages = chat.messages.filter { (it is ChatMessage.User && !it.hidden) || it is ChatMessage.Assistant }
    // A picked chat that's gone: its message takes the moon's place, so it shows on the cover screen too.
    if (messages.isEmpty() && chat.inputRequests.isEmpty() && !chat.running && !state.targetUnavailable) AssistantHero(state)
    if (messages.isNotEmpty()) {
        val scroll = rememberScrollState()
        LaunchedEffect(messages.lastOrNull()?.let { (it as? ChatMessage.Assistant)?.text?.length ?: it.key }) {
            scroll.animateScrollTo(scroll.maxValue)
        }
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(scroll).padding(top = 4.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            messages.forEach { message ->
                when (message) {
                    is ChatMessage.User -> Prompt(message)
                    is ChatMessage.Assistant -> if (message.text.isNotBlank()) Reply(message)
                    else -> Unit
                }
            }
        }
    }
    if (chat.running) {
        Row(
            Modifier.padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The action beside it says it all; "Loading" on top would only be read twice.
            Spinner(Modifier.size(14.dp).clearAndSetSemantics {})
            Text(currentAction(chat), style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    dev.hermeskotlin.ui.voice.InstantCommandNote(state.instantNote)
    if (state.targetUnavailable) {
        // Not an error to read and dismiss: a notice with the one way on, which takes the moon's place.
        ChatGoneNotice(onChooseChat)
    } else {
        (chat.error ?: state.dictation.error?.let(::briefError))?.let {
            Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(bottom = 10.dp))
        }
    }

    if (chat.inputRequests.isNotEmpty()) {
        InputRequestPanel(chat.inputRequests, connected, onAnswer = actions::answer, onStop = actions::stop.takeIf { chat.running })
        return
    }
    dev.hermeskotlin.ui.entry3.Entry3PanelChipsRow(chat, state.screen, connected) { prompt ->
        dev.hermeskotlin.ui.entry3.entry3AskAboutScreen(actions.composer, actions::setIncludeScreen, actions::send, prompt)
    }
    Composer(state, actions, connected, microphoneAllowed, onAllowMicrophone, onOpenScreenSettings)
}

/** The picked chat is gone on the gateway: says so in plain words, with Choose another chat. */
@Composable
private fun ChatGoneNotice(onChooseChat: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 12.dp)
            .clip(shape)
            .background(Theme[colors][warningSoft], shape)
            .border(1.dp, Theme[colors][warning].fade(0.35f), shape)
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            UnstyledIcon(Lucide.MessageCircleOff, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.padding(top = 2.dp).size(18.dp))
            Text(stringResource(Res.string.pl4_asst_chat_gone), style = Theme[typography][bodySmall], color = Theme[colors][textColor], modifier = Modifier.weight(1f))
        }
        Button(
            stringResource(Res.string.pl4_asst_choose_chat),
            onClick = onChooseChat,
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            leadingIcon = Lucide.MessagesSquare,
            modifier = Modifier.padding(start = 28.dp),
        )
    }
}

/** The user's prompt in the chat's bubble: the accent fill with its glow, the screen it took along above it. */
@Composable
private fun Prompt(message: ChatMessage.User) {
    val shape = userBubbleShape()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (message.attachments.isNotEmpty()) SentAttachments(message.attachments)
        Box(Modifier.fillMaxWidth(0.84f).wrapContentWidth(Alignment.End)) {
            Text(
                message.text,
                style = Theme[typography][body],
                color = Theme[colors][onUserBubble],
                modifier = Modifier
                    .glow(shape, bubbleGlow(Theme[colors][userBubble]))
                    .clip(shape)
                    .background(Theme[colors][userBubble], shape)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
    }
}

/** A reply as the chat shows one: the bot answering (or the mark and "Hermes") above the text. */
@Composable
private fun Reply(message: ChatMessage.Assistant) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ReplyHeader(message.timestamp.takeUnless { message.streaming })
        MarkdownText(message.text, streaming = message.streaming)
    }
}

/**
 * The chat's composer: what goes along on top (the screen or the part circled), the field, and a row of
 * buttons under it, circling on the left, the microphone and Send on the right.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Composer(
    state: AssistantCardState,
    actions: AssistantActions,
    connected: Boolean,
    canDictate: Boolean,
    onAllowMicrophone: () -> Unit,
    onOpenScreenSettings: () -> Unit,
) {
    val chat = state.chat
    val screen = state.screen
    val circled = state.circled
    val dictation = state.dictation
    // The whole screen goes with the call-up's first question only (in a picked chat too).
    val includeScreen = state.includeScreen && state.screenOffered
    // The picked chat is gone: nothing can be asked until another is picked in Settings.
    val askable = !state.targetUnavailable
    val hasText = actions.composer.text.isNotBlank()
    val shape = RoundedCornerShape(28.dp)
    var focused by remember { mutableStateOf(false) }
    // As in the chat: a focused field also lights the edge.
    ReleaseFocusWhenKeyboardPutAway(focused)
    val tray: (@Composable () -> Unit)? = when {
        // Nothing to ask in: the screen isn't offered either.
        !askable -> null
        circled != null -> { { CircledChip(circled, onCircleAgain = actions::startCircling, onRemove = actions::dropCircled) } }
        state.screenOffered && screen.missed -> { { ScreenUnavailable(onOpenScreenSettings) } }
        state.screenOffered && !(screen.context.isEmpty && screen.pending == 0) -> {
            { ScreenChip(screen, included = state.includeScreen, onIncluded = actions::setIncludeScreen) }
        }
        else -> null
    }
    Column(
        Modifier
            .fillMaxWidth()
            .glass(shape, Theme[colors][surface2])
            // As in the chat: a focused field lights the edge in gold.
            .then(if (focused) Modifier.border(1.dp, Theme[colors][accentStroke], shape) else Modifier)
            .onFocusChanged { focused = it.hasFocus }
            .padding(start = 4.dp, end = 6.dp, top = if (tray == null) 14.dp else 8.dp, bottom = 6.dp),
    ) {
        tray?.let { Box(Modifier.padding(start = 4.dp, bottom = 10.dp)) { it() } }
        UnstyledTextField(
            state = actions.composer,
            textStyle = Theme[typography][body],
            textColor = Theme[colors][textColor],
            cursorBrush = SolidColor(Theme[colors][accent]),
            selectionColors = LocalTextSelectionColors.current,
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            // Lists go on as in the chat's composer.
            inputTransformation = ContinueLists,
            modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp).padding(horizontal = 12.dp).commitComposingOnEnter(actions.composer, ContinueLists),
        ) {
            TextInput(
                placeholder = {
                    Text(
                        stringResource(
                            when {
                                dictation.recording -> Res.string.assistant_listening
                                dictation.transcribing -> Res.string.assistant_transcribing
                                !connected -> Res.string.assistant_connecting
                                circled != null -> Res.string.assistant_ask_circled
                                includeScreen -> Res.string.assistant_ask_screen
                                chat.hasConversation -> Res.string.assistant_ask_follow_up
                                else -> Res.string.assistant_ask_hermes
                            },
                        ),
                        style = Theme[typography][body],
                        color = Theme[colors][textTertiary],
                    )
                },
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // Circling a part works from a screenshot, before the first question or after it.
            if (screen.screenshot != null && circled == null) {
                ComposerButton(Lucide.LassoSelect, stringResource(Res.string.assistant_circle_part), onClick = actions::startCircling, enabled = true)
            }
            Spacer(Modifier.weight(1f))
            if (canDictate) {
                DictationButton(dictation, onClick = actions::toggleDictation, enabled = askable && (!chat.running || dictation.active))
            } else {
                DictationButton(dictation, onClick = onAllowMicrophone, enabled = askable)
            }
            if (chat.running && !hasText) {
                SendButton(SendIcon.Stop, onClick = actions::stop, enabled = connected)
            } else {
                // Something shown is sendable alone: it asks "What's this?" or about the screen.
                SendButton(SendIcon.Send, onClick = actions::send, enabled = askable && connected && (hasText || circled != null || includeScreen))
            }
        }
    }
}

/**
 * The screen, offered for the first question in the composer's tray: sent only once the user says yes.
 * Shows the screenshot's thumbnail and the app it came from either way.
 */
@Composable
private fun ScreenChip(screen: ScreenCapture, included: Boolean, onIncluded: (Boolean) -> Unit) {
    val context = screen.context
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Row(
        Modifier
            .clip(shape)
            .background(if (included) Theme[colors][accentSoft] else Theme[colors][surface2], shape)
            .border(if (included) 1.5.dp else 1.dp, if (included) Theme[colors][accentText] else Theme[colors][stroke], shape)
            .clickable(
                role = Role.Checkbox,
                onClickLabel = stringResource(if (included) Res.string.assistant_leave_screen_out else Res.string.assistant_include_screen),
            ) { onIncluded(!included) }
            .padding(start = 6.dp, top = 6.dp, bottom = 6.dp, end = if (included) 0.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumb = screen.screenshot?.let { rememberImageBitmap(it, maxEdge = 160) }
        Box(
            Modifier.size(width = 28.dp, height = 44.dp).clip(RoundedCornerShape(Theme[radii][radiusMedium])).background(Theme[colors][surface]),
            contentAlignment = Alignment.Center,
        ) {
            when {
                thumb != null -> Image(thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                screen.pending > 0 -> Spinner(Modifier.size(16.dp))
                else -> UnstyledIcon(Lucide.ScanText, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(18.dp))
            }
        }
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                stringResource(if (included) Res.string.assistant_this_screen else Res.string.assistant_include_this_screen),
                style = Theme[typography][label].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][textColor],
            )
            Text(
                when {
                    screen.pending > 0 && context.isEmpty -> stringResource(Res.string.assistant_reading_screen)
                    context.screenshot == null -> listOfNotNull(screen.app, stringResource(Res.string.assistant_text_only)).joinToString(" · ")
                    else -> screen.app ?: stringResource(Res.string.assistant_screenshot)
                },
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (included) {
            IconButton(Lucide.X, contentDescription = stringResource(Res.string.assistant_leave_screen_out), onClick = { onIncluded(false) })
        } else {
            Button(stringResource(Res.string.assistant_add), onClick = { onIncluded(true) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Plus)
        }
    }
}

/**
 * Android said the screen was coming and sent none of it: the assistant settings don't share the screen.
 * Says so and where to change it, instead of a chip that waits forever.
 */
@Composable
private fun ScreenUnavailable(onOpenSettings: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Row(
        Modifier
            .clip(shape)
            .background(Theme[colors][surface2], shape)
            .border(1.dp, Theme[colors][stroke], shape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 28.dp, height = 44.dp), contentAlignment = Alignment.Center) {
            UnstyledIcon(Lucide.ScanText, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f, fill = false)) {
            Text(stringResource(Res.string.assistant_cant_see_screen), style = Theme[typography][label].copy(fontWeight = FontWeight.Medium), color = Theme[colors][textColor])
            Text(
                stringResource(Res.string.assistant_turn_on_screen_text),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                // Two lines: the setting's name runs longer in most languages than in English.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Button(stringResource(Res.string.common_settings), onClick = onOpenSettings, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
    }
}

/** The part the user circled, held for their question: the crop as it is, to circle again or drop. */
@Composable
private fun CircledChip(part: ScreenContext, onCircleAgain: () -> Unit, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Row(
        Modifier
            .clip(shape)
            .background(Theme[colors][accentSoft], shape)
            .border(1.5.dp, Theme[colors][accentText], shape)
            .padding(start = 6.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val crop = part.screenshot?.let { rememberImageBitmap(it, maxEdge = 320) }
        Box(Modifier.heightIn(max = 56.dp).width(96.dp), contentAlignment = Alignment.Center) {
            // Whole, not cropped again: a wide strip should still read as the strip that was circled.
            if (crop != null) {
                Image(crop, contentDescription = stringResource(Res.string.assistant_what_you_circled), contentScale = ContentScale.Fit, modifier = Modifier.clip(RoundedCornerShape(Theme[radii][radiusMedium])))
            } else {
                Spinner(Modifier.size(16.dp))
            }
        }
        Column(Modifier.weight(1f, fill = false)) {
            Text(stringResource(Res.string.assistant_circled), style = Theme[typography][label].copy(fontWeight = FontWeight.Medium), color = Theme[colors][textColor])
            part.app?.let {
                Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(Lucide.LassoSelect, contentDescription = stringResource(Res.string.assistant_circle_again), onClick = onCircleAgain)
        IconButton(Lucide.X, contentDescription = stringResource(Res.string.assistant_remove_circled), onClick = onRemove)
    }
}

/** How long Loading waits before it shows its spinner: a call-up's read of the saved pick is usually done by then. */
private const val SPINNER_DELAY_MS = 400L
