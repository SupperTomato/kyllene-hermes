package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.entry3.Entry3MiniChat
import dev.hermeskotlin.core.livenotes.LiveNotesCard
import dev.hermeskotlin.core.livenotes.LiveNotesCardType
import dev.hermeskotlin.core.livenotes.LiveNotesDoc
import dev.hermeskotlin.core.livenotes.LiveNotesState
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.core.voice.LiveCallEndReason
import dev.hermeskotlin.core.voice.LiveCallSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.assistant.AssistantBackdrop
import dev.hermeskotlin.ui.assistant.AssistantCard
import dev.hermeskotlin.ui.assistant.AssistantCardState
import dev.hermeskotlin.ui.assistant.AssistantPhase
import dev.hermeskotlin.ui.assistant.ScreenCapture
import dev.hermeskotlin.ui.assistant.ScreenItem
import dev.hermeskotlin.ui.bedside.BedsideMood
import dev.hermeskotlin.ui.bedside.BedsideTime
import dev.hermeskotlin.ui.bedside.BedsideView
import dev.hermeskotlin.ui.calls.InCallView
import dev.hermeskotlin.ui.calls.IncomingCallView
import dev.hermeskotlin.ui.calls.PhoneCallState
import dev.hermeskotlin.ui.entry3.Entry3MiniChatView
import dev.hermeskotlin.ui.livenotes.LiveNotesTab
import dev.hermeskotlin.ui.livenotes.LiveNotesView
import dev.hermeskotlin.ui.preview.PreviewAssistantActions
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Luna's voice and assistant screens drawn to `shared/ui/build/magpie-snapshots/luna-voice-*.png` at 360×880 (2x) in
 * Night and Dawn, to compare with the mockup's Talk phone (luna-moonlight.html): the voice chat listening, thinking,
 * speaking and muted, short and long captions, push to talk with its mode choice, a call ending, the incoming call,
 * the assistant panel idle, listening and answering, entry3's mini chat, bedside mode and live notes. All invented.
 */
class LunaVoiceSnapshotsTest {

    private fun snapshot(
        name: String,
        scheme: ColorScheme,
        widthDp: Int = 360,
        heightDp: Int = 880,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        val sceneThread = SceneThread()
        ImageComposeScene(
            (widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale, fontScale),
            coroutineContext = sceneThread + handler,
        ) {
            hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme) {
                // Still: one frame of each animation, the same every run.
                CompositionLocalProvider(LocalLunaMotion provides false, LocalAccentPalette provides AccentPalette.Gold) {
                    SkyBackground(Modifier.fillMaxSize()) { content() }
                }
            }
        }.use { scene ->
            var image = sceneThread.render(scene, 0)
            for (frame in 1..10) {
                Thread.sleep(60)
                image = sceneThread.render(scene, frame * 100_000_000L)
            }
            out.writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
        }
        errors.firstOrNull { "during measure layout" !in it.message.orEmpty() }?.let { throw it }
        assertTrue(out.length() > 1000, "nothing drawn to $out")
        return out
    }

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)

    @Composable
    private fun Talk(state: VoiceChatState, lastReply: String? = null, heard: String? = null) {
        VoiceScreen(
            active = true,
            chatTitle = "Trip to Kyoto",
            state = state,
            lastReply = lastReply,
            captions = true,
            onToggleCaptions = {},
            onMinimize = {},
            onSkip = {},
            onMute = {},
            onEnd = {},
            onType = {},
            onInputMode = {},
            heard = heard,
            mobileControls = true,
        )
    }

    @Test
    fun theVoiceChatListeningThinkingSpeakingAndMuted() {
        for ((mode, scheme) in modes) {
            snapshot("luna-voice-listening-$mode", scheme) {
                Talk(VoiceChatState(VoicePhase.Listening, level = 0.12f, caption = NARA))
            }
            snapshot("luna-voice-thinking-$mode", scheme) {
                Talk(VoiceChatState(VoicePhase.Thinking, working = "Searching the web"), heard = NARA)
            }
            snapshot("luna-voice-speaking-$mode", scheme) {
                Talk(VoiceChatState(VoicePhase.Speaking, caption = SHORT_REPLY, captionIsVoice = true), heard = NARA)
            }
            snapshot("luna-voice-muted-$mode", scheme) {
                Talk(VoiceChatState(VoicePhase.Listening, live = true, muted = true), lastReply = SHORT_REPLY)
            }
        }
    }

    @Test
    fun longCaptionsAndPushToTalkWithItsModes() {
        for ((mode, scheme) in modes) {
            snapshot("luna-voice-long-captions-$mode", scheme) {
                Talk(VoiceChatState(VoicePhase.Speaking, caption = LONG_REPLY, captionIsVoice = true), heard = NARA)
            }
            snapshot("luna-voice-push-to-talk-$mode", scheme) {
                Talk(
                    VoiceChatState(VoicePhase.Listening, inputMode = VoiceInputMode.PushToTalk, waitingToTalk = true),
                    lastReply = SHORT_REPLY,
                )
            }
        }
    }

    @Test
    fun aCallEndingAndTheIncomingCall() {
        for ((mode, scheme) in modes) {
            snapshot("luna-voice-call-$mode", scheme) {
                InCallView(
                    PhoneCallState(
                        caller = "Hermes",
                        voice = VoiceChatState(VoicePhase.Speaking, live = true, caption = "The deploy finished. Shall I post the notes to the team?", captionIsVoice = true),
                    ),
                    seconds = 74,
                    onMute = {},
                    onEnd = {},
                )
            }
            snapshot("luna-voice-call-ended-$mode", scheme) {
                InCallView(
                    PhoneCallState(caller = "Hermes", voice = VoiceChatState(VoicePhase.Off, live = true), ended = true),
                    seconds = 252,
                    onMute = {},
                    onEnd = {},
                )
            }
            snapshot("luna-voice-call-summary-$mode", scheme, heightDp = 200) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LiveCallSummaryCard(LiveCallSummary(252_000, "gpt-realtime", LiveCallEndReason.You, usdPerMinute = 0.06), onDismiss = {})
                }
            }
            snapshot("luna-voice-incoming-$mode", scheme) {
                IncomingCallView("Hermes", "Needs your approval", onAnswer = {}, onDecline = {})
            }
        }
    }

    @Composable
    private fun Assistant(state: AssistantCardState) {
        Box(Modifier.fillMaxSize()) {
            // Something of the app behind the panel.
            Column(Modifier.fillMaxWidth().padding(24.dp)) { SectionLabel("Calendar") }
            AssistantBackdrop(onClose = {}) {
                AssistantCard(
                    state = state,
                    actions = PreviewAssistantActions,
                    microphoneAllowed = true,
                    onOpenLuna = {},
                    onSignIn = {},
                    onAllowMicrophone = {},
                    onOpenScreenSettings = {},
                    onClose = {},
                )
            }
        }
    }

    @Test
    fun theAssistantPanelIdleListeningAndAnswering() {
        val calendar = ScreenCapture(app = "Calendar", items = listOf("Thursday", "Dentist 09:30", "Team sync 11:00").map { ScreenItem(it) })
        for ((mode, scheme) in modes) {
            snapshot("luna-voice-assistant-idle-$mode", scheme) {
                Assistant(AssistantCardState(AssistantPhase.Ready, connected = true, screen = calendar))
            }
            snapshot("luna-voice-assistant-listening-$mode", scheme) {
                Assistant(AssistantCardState(AssistantPhase.Ready, connected = true, screen = calendar, dictation = DictationState(recording = true, level = 0.3f)))
            }
            snapshot("luna-voice-assistant-answering-$mode", scheme) {
                Assistant(
                    AssistantCardState(
                        AssistantPhase.Ready,
                        connected = true,
                        screen = calendar,
                        speaking = true,
                        chat = ChatState(
                            messages = listOf(
                                ChatMessage.User("u1", "Do I have time for a run before the team sync?"),
                                ChatMessage.Assistant(
                                    key = "a1",
                                    text = "Yes, about **50 minutes**. The dentist should be done by 10:00, and the team sync starts at 11:00.",
                                ),
                            ),
                        ),
                    ),
                )
            }
        }
    }

    @Test
    fun theMiniChatBedsideAndLiveNotes() {
        val mini = Entry3MiniChat(
            title = "Trip to Kyoto",
            lines = listOf(
                Entry3MiniChat.Line("u1", mine = true, text = "Swap Day 2 for Nara?"),
                Entry3MiniChat.Line("a1", mine = false, text = "Done: Day 2 is now Nara, with the deer park in the morning and Todai-ji after lunch."),
            ),
            running = true,
            hasMore = true,
        )
        val doc = LiveNotesDoc(context = "Biology 101, first year")
            .withSentence("Today we look at photosynthesis, which turns light into chemical energy.")
            .withCards(
                listOf(
                    LiveNotesCard(LiveNotesCardType.Definition, "Photosynthesis turns light into chemical energy.", 1),
                    LiveNotesCard(LiveNotesCardType.ExamPoint, "Where photosynthesis happens: the chloroplast.", 2),
                    LiveNotesCard(LiveNotesCardType.Question, "Why do leaves look green?", 3),
                ),
                2,
            ).first
        for ((mode, scheme) in modes) {
            snapshot("luna-voice-mini-chat-$mode", scheme, heightDp = 420) {
                Box(Modifier.fillMaxSize().padding(16.dp)) {
                    Entry3MiniChatView(mini, Modifier.fillMaxWidth().height(320.dp), composer = TextFieldState(), onOpen = {}, onClose = {})
                }
            }
            snapshot("luna-voice-bedside-$mode", scheme) {
                BedsideView(BedsideTime(21, "21:47", "Thursday 17 December"), BedsideMood.Idle, dim = false, onTalk = {}, onClose = {})
            }
            snapshot("luna-voice-live-notes-$mode", scheme) {
                Column(Modifier.fillMaxSize()) {
                    LiveNotesView(
                        state = LiveNotesState(listening = true, since = 0, begunAt = 0, level = 0.2f, doc = doc), now = 754_000,
                        context = rememberTextFieldState(doc.context), cardSeconds = 15, problem = null, tab = LiveNotesTab.Insights,
                        onTab = {}, onBack = {}, onStart = {}, onStop = {}, onCardSeconds = {}, onExport = {}, onCopy = {}, onNewChat = {}, onClear = {},
                    )
                }
            }
        }
        snapshot("luna-voice-bedside-night-dim", MoonlightNight) {
            BedsideView(BedsideTime(2, "02:13", "Friday 18 December"), BedsideMood.Night, dim = true, onTalk = {}, onClose = {})
        }
        snapshot("luna-voice-live-notes-empty-dawn", MoonlightDawn) {
            Column(Modifier.fillMaxSize()) {
                LiveNotesView(
                    state = LiveNotesState(), now = 0, context = rememberTextFieldState(), cardSeconds = 15, problem = null, tab = LiveNotesTab.Insights,
                    onTab = {}, onBack = {}, onStart = {}, onStop = {}, onCardSeconds = {}, onExport = {}, onCopy = {}, onNewChat = {}, onClear = {},
                )
            }
        }
    }

    @Test
    fun theVoiceScreenOnTheCoverScreenAndAtLargeText() {
        for ((mode, scheme) in modes) {
            snapshot("luna-voice-cover-$mode", scheme, widthDp = 340, heightDp = 350) {
                Talk(VoiceChatState(VoicePhase.Listening, level = 0.2f, caption = NARA))
            }
            snapshot("luna-voice-large-text-$mode", scheme, fontScale = 1.3f) {
                Talk(VoiceChatState(VoicePhase.Speaking, caption = LONG_REPLY, captionIsVoice = true), heard = NARA)
            }
            for ((name, inputMode) in listOf("push-to-talk" to VoiceInputMode.PushToTalk, "talk" to VoiceInputMode.Talk)) {
                val ready = VoiceChatState(VoicePhase.Listening, inputMode = inputMode, waitingToTalk = true)
                snapshot("luna-voice-$name-muted-large-text-$mode", scheme, fontScale = 1.3f) {
                    Talk(ready.copy(muted = true, waitingToTalk = false), lastReply = SHORT_REPLY)
                }
                snapshot("luna-voice-$name-ready-large-text-$mode", scheme, fontScale = 1.3f) {
                    Talk(ready, lastReply = SHORT_REPLY)
                }
            }
        }
    }

    private companion object {
        const val NARA = "Could we swap Day 2 for Nara instead? We'd like to see the deer."
        const val SHORT_REPLY = "Sure. Nara is 45 minutes from Kyoto by train, so Day 2 can start at the deer park and end at Todai-ji."
        const val LONG_REPLY = "Sure. Nara is about 45 minutes from Kyoto on the Kintetsu line, so Day 2 can start early at the deer park, " +
            "where the deer bow for crackers you can buy from the stalls. After that, Todai-ji is a short walk away: the great hall holds " +
            "a bronze Buddha fifteen metres tall. Lunch could be kakinoha-zushi near Naramachi, then the Kasuga shrine with its thousands " +
            "of lanterns in the afternoon, and the train back to Kyoto before dinner. Shall I move the tea ceremony to Day 3?"
    }
}
