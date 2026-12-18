package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.bots.SidebarMode
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.update.UpdateChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialInfo
import kotlinx.serialization.Serializable

enum class ThemeMode { System, Light, Dark }

/** The accent [AppSettings.accent] starts with: Luna's moonlight gold (the old default, Blue, moves to it once: LunaLookMigration.kt). */
const val DEFAULT_ACCENT = "Gold"

/** How much bigger or smaller than the system font size the app draws text. */
enum class TextSize(val scale: Float) {
    Small(0.9f),
    Default(1f),
    Large(1.15f),
    Largest(1.3f),
}

/** How much of the chat background shows through: [veil] is how opaque the app's background color lies over it. */
enum class WallpaperStrength(val veil: Float) {
    Faint(0.88f),
    Medium(0.75f),
    Strong(0.55f),
}

/**
 * How long a voice chat waits after you stop talking before it sends. Desktop's chat uses 1.25 s
 * and the terminal 3 s; on a phone people pause mid-thought, so the default sits between.
 */
enum class VoicePause(val millis: Long) {
    Short(1_250),
    Normal(2_000),
    Long(3_000),
    /** For thinking aloud: a pause mid-sentence doesn't send half of it. */
    Patient(5_000),
    VeryPatient(8_000),
}

/**
 * Who writes down dictation: the phone's own speech recognizer ([Device]: words appear as you talk, and
 * nothing is sent anywhere until you send the message), or the profile's speech-to-text on the gateway
 * ([Gateway]: the recording is uploaded once you stop). Device falls back to the gateway on a phone
 * without a recognizer.
 */
enum class DictationEngine { Device, Gateway }

/**
 * What a message sent while a reply is running does: [Steer] slips it into the running turn (the model
 * reads it after its current tool call), [Queue] holds it for the next turn, [StopAndSend] stops the
 * reply and sends it as a fresh turn.
 */
enum class RunningSend { Steer, Queue, StopAndSend,

    /** `session.redirect`: the model drops what it's writing and answers again with the new message, in the same turn (composer3). */
    Redirect,
}

/**
 * A setting that belongs to this device only, such as the desktop's zoom: a backup leaves it out, and a restore keeps
 * the value here. Without it, a phone's backup would reset the laptop's, since defaults are written too.
 */
@OptIn(ExperimentalSerializationApi::class)
@SerialInfo
@Target(AnnotationTarget.PROPERTY)
annotation class DeviceLocal

/**
 * A setting that only means something on a phone, such as whether the watch rings: a backup carries it, and a restore
 * takes it only from a backup a phone made. Without it, a desktop's backup would reset the phone's, since defaults are
 * written too.
 */
@OptIn(ExperimentalSerializationApi::class)
@SerialInfo
@Target(AnnotationTarget.PROPERTY)
annotation class PhoneOnly

/**
 * App-side preferences, kept on the device (not on the gateway). New fields need defaults. A renamed field keeps its
 * old name with `@JsonNames`. A field that belongs to this device only gets [DeviceLocal]. A field that only a phone
 * shows or uses gets [PhoneOnly].
 */
@Serializable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.System,
    /** Dark mode uses true black backgrounds (OLED). */
    val pureBlack: Boolean = false,
    /**
     * The accent preset's name (the design system's `AccentPalette`). A string, not an enum, so a preset that a
     * newer version added reads as the default here instead of making the whole stored settings unreadable.
     */
    val accent: String = DEFAULT_ACCENT,
    /**
     * The colored glows: behind the top of each screen; under prompts, the app mark, Send, New chat, the main
     * buttons and live subagent cards; on the voice screen; and the assistant edge's halo. Off, all flat.
     */
    val glow: Boolean = true,
    val textSize: TextSize = TextSize.Default,
    val opaqueComposer: Boolean = false,
    /**
     * The language picked in Settings › Language, as a BCP 47 tag (`de`, `pt-BR`); null follows the system. Kept here
     * on the desktop and on Android 12 and older; Android 13 and later keep the app's language themselves, so there
     * this stays unused. A tag for a language the app no longer ships reads as null.
     */
    @DeviceLocal
    val language: String? = null,
    /** How strongly the chat background (kept by [WallpaperStore]) shows, when there is one. */
    val wallpaperStrength: WallpaperStrength = WallpaperStrength.Faint,
    val showReasoning: Boolean = true,
    val showToolActivity: Boolean = true,
    /** Tokens each reply took, under it. */
    val showUsage: Boolean = true,
    /** The time under each prompt and finished reply. */
    val showTimestamps: Boolean = true,
    /** Long lines in code blocks wrap; off, a block scrolls sideways. */
    val wrapCode: Boolean = false,
    /** Show the profile's pet (when the gateway has one on) above the composer. */
    val showPet: Boolean = true,
    /** Automatically fetch linked webpages and thumbnails; off until the user opts in. */
    val showLinkPreviews: Boolean = false,
    /** Android: web links open in the browser app instead of a Custom Tab over the app. Mail and APK links are unaffected. */
    @PhoneOnly
    val openWebLinksInBrowser: Boolean = false,
    /** The gateway's Next Prompt plugin's suggested next message, over the composer once a turn ends. */
    val suggestedReplies: Boolean = true,
    /**
     * The composer suggests prompts the owner typed on the gateway's machine (the CLI's and TUI's history), read
     * from the gateway; anything shaped like a credential is left out. Off by default: it reads that history.
     */
    val promptHistory: Boolean = false,
    val voicePause: VoicePause = VoicePause.Normal,
    /** Default call destination per saved gateway; absence starts a new conversation in its selected profile. */
    val callTargets: Map<String, CallTarget> = emptyMap(),
    /** The mic for dictation in the composer and on an empty chat. Off, it goes, and the model name gets the room. */
    val dictation: Boolean = true,
    @PhoneOnly
    val dictationEngine: DictationEngine = DictationEngine.Device,
    /**
     * What the phone's own speech recognizer listens for ([DictationEngine.Device]), as a BCP 47 tag from
     * `DictationLanguages` (`en-US`); null listens for the phone's own language. The gateway's speech-to-text keeps
     * the profile's `stt.language`.
     */
    @PhoneOnly
    val dictationLanguage: String? = null,
    /** What tapping Send does while a reply is running; a long press on Send picks another for one message. */
    val runningSend: RunningSend = RunningSend.Steer,
    /**
     * What every new chat started here tells the agent first, out of sight (`putStartInstruction`), such as "I'm on
     * my phone: keep replies short". Blank: nothing. Chats already going keep what they started with.
     */
    val startInstruction: String = "",
    /** A new chat starts in the project the last one was started in, on its gateway and profile (see [lastProjects]). */
    val useLastProject: Boolean = true,
    /**
     * The folder of the project the last new chat was started in or moved to, by [lastProjectKey]. No entry: the
     * last one had no project.
     */
    val lastProjects: Map<String, String> = emptyMap(),
    /** Notify when a turn finishes while the app is in the background. */
    val notifyReplies: Boolean = true,
    /** Notify when the agent waits on an approval or a question while the app is in the background. */
    val notifyRequests: Boolean = true,
    /**
     * Replies and requests in chats other than the one on screen notify while Luna is open too, as they do
     * in the background.
     */
    val notifyOtherChatsInApp: Boolean = false,
    /**
     * While in a chat, Luna tells of the other chats: a dot on Sessions, the banner, Next and the buzz. Off by
     * default; off, nothing watches them and the gateway's live list isn't polled for them.
     */
    val otherChatsAlerts: Boolean = false,
    /** With [otherChatsAlerts], a strip over the chat when another chat replies or starts waiting on the user. */
    val otherChatsBanner: Boolean = true,
    /** With [otherChatsAlerts], a short buzz when another chat starts waiting on the user (not for replies). */
    @PhoneOnly
    val otherChatsVibrate: Boolean = true,
    /**
     * Bot messages reach the phone off the gateway's network too, end-to-end encrypted through ntfy (herald-push).
     * The one thing that keeps Luna up in the background, with a quiet notification.
     */
    val pushAnywhere: Boolean = false,
    val liveUpdates: Boolean = false,
    /** The agent may use tools on this phone ([phoneToolsOn]); off, none of them, whatever their own switches say. */
    val phoneTools: Boolean = false,
    /** The phone tools switched on, by gateway name (`PhoneTool.id`). Each starts off. */
    val phoneToolsOn: List<String> = emptyList(),
    /** Per-tool write/action confirmation preferences, keyed by `PhoneTool.id`; does not enable a tool or grant Android access. */
    @PhoneOnly
    val phoneToolsAsk: Map<String, Boolean> = emptyMap(),
    /**
     * An approval or a question from a chat out of sight rings like an incoming call instead of a plain notification.
     * Only with [phoneTools] on (see [ringsForAnswers]). It only ever rings this phone: the agent never calls anyone.
     */
    @PhoneOnly
    val phoneRings: Boolean = false,
    /** Answering such a call puts Hermes on the line to ask it aloud, with no chat on screen; off, Answer opens the chat. */
    @PhoneOnly
    val phoneRingsTalk: Boolean = true,
    /**
     * Such a call rings Luna on the watch too, where answering puts Hermes on the line in a live call. Only when the
     * gateway talks live, since the watch has no chat to open instead.
     */
    @PhoneOnly
    val watchRings: Boolean = true,
    /**
     * Nothing rings from [quietFrom] to [quietUntil], minutes into the day on this phone's clock: the agent's calls
     * don't get through, and an approval or a question is the usual notification (see `quietNow`).
     */
    @PhoneOnly
    val quietHours: Boolean = false,
    @PhoneOnly
    val quietFrom: Int = 22 * 60,
    @PhoneOnly
    val quietUntil: Int = 7 * 60,
    /** Ask GitHub, where the app is published, whether a newer release is out. */
    val checkForUpdates: Boolean = true,
    /** Ask for a fingerprint, face or the screen lock when Luna opens, and keep it out of Recents. */
    val appLock: Boolean = false,
    /** Models starred in the model picker (`provider/id`, see `ModelOption.starKey`), first starred first. */
    val starredModels: List<String> = emptyList(),
    /** Models last picked in the model picker (`provider/id`), newest first. */
    val recentModels: List<String> = emptyList(),
    /** The sidebar's Pinned section is folded: only pinned chats that are open or have something going on show. */
    val pinnedCollapsed: Boolean = false,
    /** The sidebar's Threads section is folded the same way: only threads that are open or have something going on show. */
    val threadsCollapsed: Boolean = false,
    /** The sidebar shows its projects as one button that opens a list, not a row of chips that scrolls sideways. */
    @DeviceLocal
    val projectsAsDropdown: Boolean = false,
    /** The Chats / Bots switch at the top of the sidebar. Off, the sidebar always shows [sidebarView]. */
    val sidebarModeSwitch: Boolean = true,
    /** What the sidebar shows while [sidebarModeSwitch] is off; with the switch, the side last picked on each gateway shows. */
    val sidebarView: SidebarMode = SidebarMode.Chats,
    /** The sidebar's pages (Inbox, Scheduled, Archived and the rest) as buttons above the chats. Off, none of them. */
    val sidebarNav: Boolean = true,
    /**
     * The sidebar pages left out of [sidebarNav], by name (`SidebarPage.name`). What's hidden is kept, not what's shown,
     * so a page a newer version adds shows until it's turned off. Kept while [sidebarNav] is off, for when it's back on.
     */
    val sidebarNavHidden: List<String> = emptyList(),
    /** Desktop: closing the window keeps Luna in the tray, still telling of replies and questions. */
    @DeviceLocal
    val closeToTray: Boolean = false,
    /** Desktop: Ctrl+Shift+Space from any app opens a small composer that sends to the open chat. */
    @DeviceLocal
    val quickEntry: Boolean = true,
    /** Desktop: how big everything is drawn, in percent (Ctrl+= and Ctrl+-). */
    @DeviceLocal
    val zoom: Int = 100,
    /** Desktop: the sidebar's width in dp, as its edge was last dragged to. */
    @DeviceLocal
    val sidebarWidth: Int = 304,
    @DeviceLocal
    val detailRailWidth: Int? = null,
    /** Whether the docked sidebar was last left open on this device. */
    @DeviceLocal
    val dockedSidebarOpen: Boolean = true,
    // --- Connection, notifications and offline (port/connect-notify) ---
    /**
     * Notifications anywhere keeps working while Android's Battery Saver is on. Off (the default), it pauses while
     * Luna is out of sight and picks up again when Battery Saver ends or Luna is opened: the registration and the
     * Inbox subscriptions stay as they are (see [pausedByBatterySaver]).
     */
    @PhoneOnly
    val pushInBatterySaver: Boolean = false,
    /** The ntfy server Notifications anywhere uses (`https://…`); blank for ntfy.sh. See [pushServerOrDefault]. */
    val pushServer: String = "",
    /**
     * The UnifiedPush distributor app (its package) that holds the push connection instead of Luna's own ntfy
     * stream; blank for Luna's own. Its own on each phone: the app is installed there.
     */
    @DeviceLocal
    val pushDistributor: String = "",
    /** Chats whose notifications are muted, as [mutedChatKey]s. Every other chat still alerts. */
    val mutedChats: List<String> = emptyList(),
    /** Projects whose chats' notifications are muted, as [mutedProjectKey]s. */
    val mutedProjects: List<String> = emptyList(),
    /** A prompt sent while the gateway can't be reached waits in an outbox and goes once it's back. */
    val offlineOutbox: Boolean = true,
    /** A finished-reply notification offers the Next Prompt plugin's suggested reply as a one-tap answer. */
    @PhoneOnly
    val notifySuggestedReplies: Boolean = true,
    /** Sidebar rows, the Running filter and the chat options button show background processes and subagents. */
    val backgroundWorkIndicators: Boolean = true,
    /**
     * The dark theme's style (`DarkStyle.key`): moonlight (Luna's Night, with Dawn as its light side), or graphite, Ayu,
     * Gruvbox, Kanagawa, Vesper, Hyperliquid, Olympus.
     */
    val darkStyle: String = LUNA_DEFAULT_DARK_STYLE,
    /** Model setups saved as one-tap chips in the model sheet, oldest first. */
    val modelPresets: List<dev.hermeskotlin.core.models.ModelPreset> = emptyList(),
    /** A flip phone's cover screen draws everything a little smaller, so the chat and composer fit it. */
    @PhoneOnly
    val compactCoverScreen: Boolean = true,
    /** The Bots list's Side chats section is folded: only the open side chat shows. */
    val sideChatsCollapsed: Boolean = false,
    /** Reading mode: a quieter, top-aligned transcript without timestamps, usage, pet or wallpaper. */
    val readingMode: Boolean = false,
    /** Scheduled routine runs show in chat transcripts; off hides them (display only: routines still run). */
    val showRoutines: Boolean = true,
    /** A thin strip above the chat: its context window, the model and what the agent is doing. */
    val showContextBar: Boolean = true,
    /** Stored replies take their tokens and time from the gateway's turn-stats plugin, when it has one. */
    val replyTimingsFromGateway: Boolean = false,
    /** Phone: a left swipe in the open chat opens the next chat with something new, or a new chat; off by default. */
    @PhoneOnly
    val chatSwipeLeft: ChatSwipeAction = ChatSwipeAction.DoNothing,
    /** Phone: the keyboard goes down once a prompt is sent, so the reply has the screen. */
    @PhoneOnly
    val hideKeyboardAfterSend: Boolean = false,
    /**
     * A live call on this device hangs up after this many seconds of silence on both sides (1–60; 0 never). Read when a
     * call starts; Hermes working holds it. Not a limit on how long a call lasts.
     */
    val liveCallSilenceSeconds: Int = 0,
    /** The same for a live call held by the watch: set here, sent with each call, which the watch ends. */
    @PhoneOnly
    val watchLiveSilenceSeconds: Int = 0,
    /**
     * Live call transcripts are kept on this device (sealed, by verified account, gateway and chat), and the next live
     * call in the same chat opens with them, so the voice remembers earlier calls.
     */
    val liveCallMemory: Boolean = true,
    /**
     * Android: a live call is registered as a self-managed system call, so Bluetooth headset buttons, Wear OS and
     * Android Auto can answer, mute and end it.
     */
    @PhoneOnly
    val liveCallControls: Boolean = false,
    /**
     * The voice chat and the gateway's dictation stream the microphone to the profile's speech-to-text as it hears it
     * (`/api/audio/transcribe-stream`), so the words show as they're said and are ready moments after. A gateway
     * without live speech-to-text gets the recording whole, as before.
     */
    val listenLiveWords: Boolean = true,
    /**
     * With live words in the voice chat, the pause that sends a turn follows them: shorter after a finished sentence,
     * longer after one that trails off ("and…", "um").
     */
    val listenSmartPause: Boolean = true,
    /** Talking over a reply cuts in on this phone, where the profile has it on too (`voice.barge_in`). */
    @PhoneOnly
    val listenCutIn: Boolean = true,
    /**
     * The least level that can cut in on this phone's microphone, whatever the room's floor makes of the bar, so road
     * noise stays under it; set from the voice chat's noise meter. 0 sets none.
     */
    @DeviceLocal
    val listenNoiseLine: Float = 0f,
    /** A reply to a prompt that was dictated is read aloud once it's finished. */
    val listenReadSpokenReplies: Boolean = false,
    /** Typing and sending a message ends a voice chat or live call that's on, rather than only quieting it. */
    val listenTypingEndsCall: Boolean = false,
    /** Saying only "send", "clear", "new chat", "read again" or "stop" while dictating does it instead of writing it. */
    val listenDictationCommands: Boolean = false,
    /** The voice chat listens with the phone's own speech recognizer, in the dictation language, not the gateway's. */
    @PhoneOnly
    val listenVoiceChatOnDevice: Boolean = false,
    /** The screen stays on while a voice chat is open, so it can be followed from a car holder (dictation always does). */
    @PhoneOnly
    val voiceKeepScreenOn: Boolean = true,
    /** The voice chat's sounds: one as it starts listening, another once it has taken what was said. */
    val voiceCues: Boolean = true,
    /** A long reply is said as its start and a pointer to the chat, keeping its question, as Hermes Desktop does. */
    val voiceShortReplies: Boolean = true,
    /** Read aloud and the voice chat fall back to the phone's own text-to-speech when the gateway can't voice a reply. */
    @PhoneOnly
    val voiceDeviceSpeech: Boolean = true,
    /** How the voice chat started from a chat takes what's said: hands-free, push to talk or Talk ([VoiceInputMode]). */
    val voiceInputMode: VoiceInputMode = VoiceInputMode.Automatic,
    /**
     * A voice chat started from a chat is a live call when the profile picks GPT-Live. Off, it's always the chained
     * chat (listen, send, read aloud) in [voiceInputMode]. Calls that ring keep the profile's voice.
     */
    val voiceLiveCalls: Boolean = true,
    /**
     * Push to talk or Talk waiting for a press keeps going with Luna out of sight, so the earphones' or the car's
     * button still records with the phone locked or in a pocket. Off, it ends there and the button goes back to music.
     */
    @PhoneOnly
    val voiceBackgroundButton: Boolean = false,
    /**
     * A headset with a microphone (Bluetooth earbuds, a car's hands-free, a wired headset) takes the voice chat as a
     * call: its microphone listens and the voice plays in it. Off, it plays like music and the phone's microphone listens.
     */
    @PhoneOnly
    val voiceHeadsetCallAudio: Boolean = true,
    /**
     * In the voice chat, the wait for a reply is said: "Checking that now." once the agent goes quiet or starts a tool,
     * then a progress line now and then for a long tool, until the reply is written (as Hermes Desktop does).
     */
    val voiceNarration: Boolean = true,
    // Ways into the app by voice (AssistantEntrySettings.kt).
    /** Android: what invoking the digital assistant opens; defaults to the overlay panel. */
    @PhoneOnly
    val assistantLaunch: AssistantLaunch = AssistantLaunch.Panel,
    /**
     * Android: the chat or bot the digital assistant answers in, per saved gateway (its URL). Absent, or a new chat: a
     * new chat each call-up as the profile Luna is on. A bot (the voice assistant profile set up in Settings is one)
     * answers in a new chat as that profile; a stored chat is opened every time.
     */
    @PhoneOnly
    val assistantTargets: Map<String, CallTarget> = emptyMap(),
    /** Android: saying one of [wakePhrases] starts the voice action hands-free (on-device recognizer). Off by default. */
    @PhoneOnly
    val wakePhrase: Boolean = false,
    /** The wake phrases, comma-separated, as typed in Settings. */
    @PhoneOnly
    val wakePhrases: String = WAKE_PHRASES_DEFAULT,
    /** Android: the wake phrase is listened for with the app out of sight too, while the screen is on. Off by default. */
    @PhoneOnly
    val wakeStandby: Boolean = false,
    /**
     * Android: after a spoken request in a chat, its later turns nobody asked for here (background work finishing, a
     * scheduled job's note) are read aloud, until text is sent. Off by default.
     */
    @PhoneOnly
    val readLaterRepliesAloud: Boolean = false,
    /**
     * Long reasoning, routine and system-message sections open in a details view (beside the chat on a desktop, full
     * screen on a phone); off, they open in place, with a floating Close while they're read. This device's own pick.
     */
    @DeviceLocal
    val longSectionsInDetails: Boolean = true,
    /** Bedside mode keeps the screen on while it shows (BedsideMode.kt). This device's own pick. */
    @DeviceLocal
    val bedsideKeepScreenOn: Boolean = true,
    /** Bedside mode dims from 22:00 to 07:00, the phone's window brightness too. This device's own pick. */
    @DeviceLocal
    val bedsideDimAtNight: Boolean = true,
    /**
     * Android: scheduled-job results from local alarms set after each job's next run, without Notifications anywhere
     * or a socket kept open (CronAlarms). Off by default.
     */
    @PhoneOnly
    val cronAlarms: Boolean = false,
    // Phone tools, round 2 (PhoneTools2Settings.kt).
    /**
     * Android: simple commands said or typed to the voice chat or the assistant panel ("set a timer for 5 minutes",
     * "flashlight on", "call Sam") run on the phone at once, without a turn through Hermes. Off by default.
     */
    @PhoneOnly
    val instantCommands: Boolean = false,
    /** Android: each turn carries the phone's time zone, device, language, battery and network for the model. Off by default. */
    @PhoneOnly
    val phoneContext: Boolean = false,
    /** Android: with [phoneContext], roughly where the phone is (its last known place, to about 100 m). Off by default. */
    @PhoneOnly
    val phoneContextLocation: Boolean = false,
    // How dictation listens, round 2 (Listening2Settings.kt).
    /**
     * A name put right in a dictated message before it's sent is remembered on the device, and written that way in
     * later dictations once it's been put right twice (DictationVocabulary). Off by default.
     */
    val listen2LearnWords: Boolean = false,
    /** Names and terms dictation should know, comma-separated: the phone's recognizer expects them, and they're spelled so. */
    val listen2KnownWords: String = "",
    /** Every dictation goes through fixed word rules: fillers, spoken self-corrections, numbers (cleanDictation). Off by default. */
    val listen2CleanUp: Boolean = false,
    /** The composer's mic: hold to talk, tap to start and stop, double-tap for a voice chat. Off by default. */
    val listen2MicGestures: Boolean = false,
    /** A chat's dictation is sent once it's written down where the profile's `voice.submit_mode` is `direct`. Off by default. */
    val listen2FollowSubmitMode: Boolean = false,
    // Speech engines (SpeechEngineSettings.kt, SpeechEnginesSettings.kt).
    /** Who writes down recordings: the gateway, a self-hosted Wyoming Whisper server, or a model on this phone. */
    val speechInputSource: SpeechInputSource = SpeechInputSource.Hermes,
    /** Who voices replies: the gateway, or a self-hosted Wyoming Piper server. */
    val speechOutputSource: SpeechOutputSource = SpeechOutputSource.Hermes,
    /** The Wyoming Whisper server, `host[:port]`; blank: the gateway's host on [WYOMING_STT_PORT]. */
    val wyomingSttAddress: String = "",
    /** The Wyoming Piper server, `host[:port]`; blank: the gateway's host on [WYOMING_TTS_PORT]. */
    val wyomingTtsAddress: String = "",
    /** The Piper voice to ask for by name; blank: the server's own. */
    val wyomingTtsVoice: String = "",
    /** Android: which downloaded speech model writes recordings down with [SpeechInputSource.OnDevice]. */
    @PhoneOnly
    val onDeviceSpeechModel: String = "whisper-tiny-int8",
    /**
     * Android: the speech recognition service the phone's recognizer is: blank, the device's default order; `on-device`,
     * Android's on-device recognizer; otherwise a service's flattened component name.
     */
    @PhoneOnly
    val speechRecognizerService: String = "",
    /** Android: the phone's recognizer is asked to keep the audio on the phone (offline recognition). Off by default. */
    @PhoneOnly
    val speechRecognizerOffline: Boolean = false,
    // How replies are spoken and played (VoiceOutputSettings.kt).
    /** Spoken lines that come out quiet (a whisper tag, a soft voice) are raised to a normal loudness on this device. */
    val voiceLevelQuiet: Boolean = true,
    /** In the voice chat, a soft short tone now and then while the agent works in silence, so it doesn't feel dropped. */
    val voiceWaitingTone: Boolean = false,
    /** The voice chat tells the agent when its last spoken line wasn't heard to the end, or was played again. */
    val voicePlaybackFeedback: Boolean = true,
    /** Android: the text-to-speech engine the phone's own voice uses (its package); empty, the device's default. */
    @PhoneOnly
    val deviceSpeechEngine: String = "",
    /** Android: the phone's own voice's speaking rate, 1 being normal. */
    @PhoneOnly
    val deviceSpeechRate: Float = 1f,
    /** Android: the phone's own voice's pitch, 1 being normal. */
    @PhoneOnly
    val deviceSpeechPitch: Float = 1f,
    /** New chats let the model tag replies with a mood, which tints the voice's orb; the tags are never shown or said. */
    val voiceMoodTags: Boolean = false,
    /** Android: a small bubble floats over other apps while a voice chat runs with Luna out of sight. */
    @PhoneOnly
    val voiceChatBubble: Boolean = false,
    /** Android: new notifications from the apps picked ([readNotificationsApps]) are read aloud. Off by default. */
    @PhoneOnly
    val readNotificationsAloud: Boolean = false,
    /** Android: the apps (package names) whose notifications are read aloud. */
    @PhoneOnly
    val readNotificationsApps: List<String> = emptyList(),
    /** Android: only while the screen is off. */
    @PhoneOnly
    val readNotificationsScreenOff: Boolean = true,
    /** Android: only while headphones or earbuds are connected. */
    @PhoneOnly
    val readNotificationsHeadphones: Boolean = true,
    /** Android: nothing is read between these minutes of the day (start, end); equal, no quiet hours. */
    @PhoneOnly
    val readNotificationsQuietStart: Int = 22 * 60,
    @PhoneOnly
    val readNotificationsQuietEnd: Int = 7 * 60,
    /** Live notes: what the sessions are about (course, topic, level, language), kept for the next one. */
    val liveNotesContext: String = "",
    /** Live notes: seconds between insight cards. */
    val liveNotesCardSeconds: Int = 15,
    // Ways in for automations (AutomationEntrySettings.kt), each off until turned on: each lets something outside start Luna.
    /** Android: a headset's or car's voice-command button (a long press) starts a voice chat. */
    @PhoneOnly
    val automationHeadsetButton: Boolean = false,
    /** Android: "Ask Hermes" in other apps' text-selection menu, which sends a prompt about the selection in a new chat. */
    @PhoneOnly
    val automationSelectionMenu: Boolean = false,
    /** Android: other apps (Tasker, Bixby Routines, adb) may open the ask bar, filled in and listening; sending takes a tap. */
    @PhoneOnly
    val automationAskBar: Boolean = false,
    /** Android: Tasker's action, for apps approved when it's set up, sends prompts in the background and gets the replies. */
    @PhoneOnly
    val automationTasker: Boolean = false,
    /** Models and usage: custom model ids, spend budgets, reply length, quick questions (ModelsUsageSettings.kt). */
    val modelsUsage: ModelsUsageSettings = ModelsUsageSettings(),
    /** Android: the model the digital assistant's chats answer with; null keeps the chat's own (AssistantModel.kt). */
    @PhoneOnly
    val assistantModel: AssistantModelChoice? = null,
    /** The chat's top bar has a switch for Hermes's approval mode (Manual, Smart, Off). */
    val approvalModeButton: Boolean = true,
    /** Beside a long chat, where there's room by the reading column, a rail with a tick per prompt to jump to. */
    @DeviceLocal
    val promptNavigatorRail: Boolean = true,
    // Phone access, round 3 (PhoneAccessSettings.kt).
    /**
     * Android: the phone registers with the official hermes-mobile-app-connector plugin (its device queue) for the agents
     * given access, so phone tools work on a Hermes without herald-push. Off by default.
     */
    @PhoneOnly
    val phoneConnector: Boolean = false,
    /** A link or card action in a chat whose agent read phone data opens only after a confirm showing its address. */
    val phoneDataGuard: Boolean = true,
    /** Android: once a day the phone sends the gateway the day's Health Connect summary ([healthDailyMetrics]). Off by default. */
    @PhoneOnly
    val healthDailySync: Boolean = false,
    /** The Health categories the daily summary carries. */
    @PhoneOnly
    val healthDailyMetrics: List<String> = listOf("steps", "active_energy", "sleep", "workouts", "heart_rate"),
    // --- The app itself and the desktop build (port3/app-desktop) ---
    /**
     * Where a crash report goes when Send is tapped on it: the user's own OTLP/HTTP collector. Blank (the default):
     * nowhere, and crashes only ever show on this device.
     */
    @DeviceLocal
    val crashCollector: String = "",
    /** App settings shared with the other devices on the same gateway (`SettingsSync`). Off until turned on here. */
    @DeviceLocal
    val settingsSync: Boolean = false,
    /** Which releases the update check offers: full releases only, or pre-releases too. */
    val updateChannel: UpdateChannel = UpdateChannel.Stable,
    /** Android: an update downloads only on Wi-Fi (an unmetered network, Data Saver off); otherwise it waits. */
    @PhoneOnly
    val updateWifiOnly: Boolean = false,
    /** After an update, what changed since the version last opened here, once (from the release's notes). */
    val whatsNew: Boolean = true,
    /** Desktop: the app's icon in the dock or taskbar shows how many chats wait on the user. */
    @DeviceLocal
    val dockBadge: Boolean = true,
    /** Desktop on Linux: selected text fills the PRIMARY selection, and a middle click in a text field pastes it. */
    @DeviceLocal
    val primarySelection: Boolean = true,
    // --- Notifications, round 3 (core/notify3, Notify3*.kt) ---
    /** Automations and deliveries: a finished cron run's notification. On, as before. */
    val notifyAutomations: Boolean = true,
    /** The gateway going away and coming back, while Luna holds the connection out of sight. */
    val notifyGatewayStatus: Boolean = false,
    /** A sub-agent finishing its delegated task while Luna is out of sight. */
    val notifySubagents: Boolean = false,
    /** Finished replies to prompts sent from another device: always, only when away from it, never. */
    @PhoneOnly
    val notifyDesktopReplies: dev.hermeskotlin.core.notify3.Notify3DesktopReplies = dev.hermeskotlin.core.notify3.Notify3DesktopReplies.Always,
    /** What quiet hours ([quietFrom] to [quietUntil]) do to notifications: nothing, silent, or held for a digest. */
    @PhoneOnly
    val notifyQuietMode: dev.hermeskotlin.core.notify3.Notify3QuietMode = dev.hermeskotlin.core.notify3.Notify3QuietMode.Off,
    /** After this many notifications in a day the rest arrive silently; 0 sets no cap. */
    @PhoneOnly
    val notifyDailyCap: Int = 0,
    /** Chats muted for a while, as [mutedChatKey] → when the mute ends (epoch ms). */
    val mutedChatsUntil: Map<String, Long> = emptyMap(),
    /** Notifications say only that something arrived: no chat name, reply text or request. */
    val notifyHideContent: Boolean = false,
    /** A bot's messages can float as an Android conversation bubble (Android 11 and later). */
    @PhoneOnly
    val notifyBubbles: Boolean = false,
    /** A prompt queued behind a running turn shows as a notification with Send now and Cancel, out of sight. */
    @PhoneOnly
    val notifyQueuedPrompts: Boolean = false,
    /** Kanban cards: a bot asking, a card stopping, or a bot finishing one, while Luna is out of sight. */
    val notifyKanban: Boolean = false,
    /** Per cron job (`bot/job`): a pattern its report must match for the run to notify; none notifies every run. */
    val cronNotifyPatterns: Map<String, String> = emptyMap(),
    /** The ntfy topic the gateway's shell hooks post to; blank while push through hooks is off. This phone's own. */
    @DeviceLocal
    val hookPushTopic: String = "",
    /** A short sound when a reply finishes while Luna is in sight. */
    val replyFinishedSound: Boolean = false,
    val replyFinishedTone: dev.hermeskotlin.core.notify3.Notify3Tone = dev.hermeskotlin.core.notify3.Notify3Tone.Chime,
    /** Short buzzes as a turn goes (starts, tools, finishes, fails, needs you), in sight. */
    @PhoneOnly
    val turnHaptics: Boolean = false,
    /** The terminal may open a shell on the gateway computer from this device (Gateway admin › Terminal). Off by default. */
    @DeviceLocal
    val terminalHostShell: Boolean = false,
    /**
     * Android: when a gateway on the tailnet stops answering and the Tailscale VPN is down, ask Tailscale to connect and
     * retry until the gateway answers (reach/ReachWatcher.kt). Off by default.
     */
    @PhoneOnly
    val tailscaleAutoConnect: Boolean = false,
    /** Live calls, round 3: call cap and cost, follow-ups, tasks, standby, captions, music, phone calls (LiveCalls3Settings.kt). */
    val liveCalls3: LiveCalls3Settings = LiveCalls3Settings(),
    /** Dictation and voice capture in the composer, round 3 (Dictation3Settings.kt). */
    val dictation3: Dictation3Settings = Dictation3Settings(),
    /** Read aloud: language per reply or sentence, the player, Replay, waveforms (VoiceOutput3Settings.kt). */
    val voiceOutput3: VoiceOutput3Settings = VoiceOutput3Settings(),
    /** Android: voices per language and bot, streamed-speech cushion, Kokoro, private notifications (VoiceOutput3Settings.kt). */
    @PhoneOnly
    val voiceOutput3Phone: VoiceOutput3PhoneSettings = VoiceOutput3PhoneSettings(),
    /** Chats, profiles and search (chats3): fresh chat after a pause, private profiles, tabs, session rail. */
    val chats3: Chats3Settings = Chats3Settings(),
    /** Background refresh of pinned and recent chats, on Wi-Fi and on mobile data. */
    @PhoneOnly
    val chats3Prefetch: Chats3PrefetchSettings = Chats3PrefetchSettings(),
    /** Round-3 phone tools: alarms kept in the app, direct calls and texts, the intents allowlist, action tiles. */
    @DeviceLocal
    val phoneTools3: PhoneTools3Settings = PhoneTools3Settings(),
    /** The proactive assistant: recaps, the summary across bots, panels, the ideas feed (core/proactive). */
    val proactive: dev.hermeskotlin.core.proactive.ProactiveSettings = dev.hermeskotlin.core.proactive.ProactiveSettings(),
    /** Gateway and turn status in the chat: stalled-turn notice, asking again after a limit, host warnings (GatewayEventsSettings.kt). */
    val gatewayEvents: GatewayEventsSettings = GatewayEventsSettings(),
    /** Approvals and calls, round 3: countdown, reminder, slide to approve, answering by voice (Approvals3Settings.kt). */
    val approvals3: Approvals3Settings = Approvals3Settings(),
    /** This phone's approvals and calls: fingerprint before Allow, lock on screen off, auto-answer, ringtones. */
    @DeviceLocal
    val approvals3Phone: Approvals3PhoneSettings = Approvals3PhoneSettings(),
    /** Hands-free listening, round 3: neural end of speech, Voice Match, the wake phrase's extras, look and shake to talk. */
    @PhoneOnly
    val wakeListening3: WakeListening3Settings = WakeListening3Settings(),
    /** Pasted links as `@url:`, long pastes as `paste.txt`, video frames as pictures (FilesAttachmentsSettings.kt). */
    val filesAttachments: FilesAttachmentsSettings = FilesAttachmentsSettings(),
    /** The composer and message actions, round 3: scheduling from what's typed, saved prompts, modes, per-chat display (Composer3Settings.kt). */
    val composer3: dev.hermeskotlin.core.composer3.Composer3Settings = dev.hermeskotlin.core.composer3.Composer3Settings(),
    /** Reply text rendering, round 3: smooth streaming, footnote and reply chips, Obsidian links, auto-link rules (Markdown3Settings.kt). */
    val markdown3: Markdown3Settings = Markdown3Settings(),
    /** Several bots at once (rooms-bots): rooms' bot rounds, the notice when a bot uses its browser or screen (RoomsBotsSettings.kt). */
    val roomsBots: RoomsBotsSettings = RoomsBotsSettings(),
    /** Triggers, share actions, shortcuts, widgets, the assistant's gestures, Tasker events (EntryAutomation3Settings.kt). */
    @PhoneOnly
    val entryAutomation3: EntryAutomation3Settings = EntryAutomation3Settings(),
    /** Watch and wearables, round 3: the camera in voice mode (Wear3Settings.kt). */
    @PhoneOnly
    val wear3: Wear3Settings = Wear3Settings(),
    /** This phone's Bluetooth voice pendant, never in a backup (Wear3Settings.kt). */
    @DeviceLocal
    val wear3Device: Wear3DeviceSettings = Wear3DeviceSettings(),
    /** Appearance, round 3: typeface, the gateway's skin, the palette editor and saved themes, high contrast, blob faces. */
    val appearance3: Appearance3Settings = Appearance3Settings(),
    /** This device's appearance: an installed Galaxy font, the pet over other apps (Appearance3Settings.kt). */
    @DeviceLocal
    val appearance3Device: Appearance3DeviceSettings = Appearance3DeviceSettings(),
    /** Cards and widgets in replies, round 3: reply choices, diagrams and charts, video cards, files changed, the memory notice, the PR card (ReplyCardsSettings.kt). */
    val replyCards: ReplyCardsSettings = ReplyCardsSettings(),
    /** Sensitive Android powers, all off: the Hermes keyboard, the talk key, Run in Termux (SensitiveControlSettings.kt). This device's only. */
    @DeviceLocal
    val sensitiveControl: SensitiveControlSettings = SensitiveControlSettings(),
    // --- Luna's look (designsystem LunaSky.kt, ui settings/LunaSkySettingsRows.kt) ---
    /** Stars twinkle slowly in the sky behind the home screen (Night only; still with reduced motion or battery saver). */
    val lunaSkyStars: Boolean = true,
    /** The soft moonglow and colour wash behind the top of each screen. */
    val lunaSkyGlow: Boolean = true,
    /** Hermes's moon is lit as tonight's real moon; off, it is always a calm crescent. */
    val lunaRealMoon: Boolean = true,
    /** The one-time move from the old default look (graphite and Blue) to Moonlight and Gold has run (LunaLookMigration.kt). */
    @DeviceLocal
    val lunaLookMigrated: Boolean = false,
    // --- Luna's shell: the menu sheet and the wide sidebar's pages (ui/shell/LunaDestinations.kt) ---
    /** The menu's pages in the order Edit this menu put them, by name (`LunaDestination.name`); empty, the usual order. */
    val lunaMenuOrder: List<String> = emptyList(),
    /** The menu's pages Edit this menu hid, by name. Settings can't be hidden; a hidden page stays in search. */
    val lunaMenuHidden: List<String> = emptyList(),
    /** A bot's screen (core/botscreen): Copy and Paste with it while in control, off. This device's only. */
    @DeviceLocal
    val botScreen: dev.hermeskotlin.core.botscreen.BotScreenSettings = dev.hermeskotlin.core.botscreen.BotScreenSettings(),
    /** The chat list and bots across signed-in gateways (chatlist4, ChatList4Settings.kt). */
    val chatList4: ChatList4Settings = ChatList4Settings(),
    /**
     * The app relays messages between bots on different signed-in gateways while it is open (chatlist4, BotRelay.kt).
     * Off until turned on; this device's only, so two devices never relay the same gateways at once.
     */
    @DeviceLocal
    val chatList4Relay: Boolean = false,
    /** Texts, notifications and codes for the agent, all off: Settings › Phone › Messages and notifications (core/messages4). This device's only. */
    @DeviceLocal
    val messages4: dev.hermeskotlin.core.messages4.Messages4Settings = dev.hermeskotlin.core.messages4.Messages4Settings(),
    // --- Talk on the phone, round 4 (ui voice/TalkOwnReply.kt, TalkHeadsetBackground.kt) ---
    /**
     * Talk reads only its own request's final reply, matched by its admission or its own turn (TalkReceipt), once; off,
     * Talk reads the reply as the rest of the voice chat does. Off by default until it has run on the phone.
     */
    @PhoneOnly
    val talkOwnReplyOnly: Boolean = false,
    /**
     * The earphones' play/pause starts Talk on the open chat while Luna is out of view: armed for a while after leaving
     * it, with a notification that turns it off (TalkHeadsetBackground). Off by default.
     */
    @PhoneOnly
    val talkHeadsetOutOfView: Boolean = false,
    /** Reply rendering, round 4: sortable tables, the pinned first column, the JSON tree, reply formats (Replies4Settings.kt). */
    val replies4: Replies4Settings = Replies4Settings(),
    /** Ways in, round 4: Luna's own tailnet node, off until turned on (transport/TransportSettings.kt). This device's only. */
    @DeviceLocal
    val transports4: dev.hermeskotlin.core.transport.Transports4Settings = dev.hermeskotlin.core.transport.Transports4Settings(),
    /** The E Ink look and volume-key paging, off unless picked; this device's only (EInk4Settings.kt). */
    @DeviceLocal
    val eInk4: EInk4Settings = EInk4Settings(),
    // --- Round 4 operations (core/ops4/Ops4Settings.kt) ---
    /** The iteration meter and the chat's scheduled-jobs chip. */
    val ops4: dev.hermeskotlin.core.ops4.Ops4Settings = dev.hermeskotlin.core.ops4.Ops4Settings(),
    /** Host health alerts and the connection timing log, this device's only and off until turned on. */
    @DeviceLocal
    val ops4Device: dev.hermeskotlin.core.ops4.Ops4DeviceSettings = dev.hermeskotlin.core.ops4.Ops4DeviceSettings(),
    // --- chatextras4 (round 4) ---
    /**
     * Hermes may put steps you must do on a chat's For me list by itself (the luna-for-me plugin's `request_human_task`
     * tool). Off, such a request shows as a card with an Add button and nothing is added until you tap it.
     */
    val forMeFromHermes: Boolean = false,
    /** Speech in and out, round 4: Whisper's phantom phrases, priming, the silent headset microphone, the speech server's model and voice, spoken digests, adaptive volume (Voice4Settings.kt). */
    val voice4: Voice4Settings = Voice4Settings(),
    /** Push and approvals (push4): the connector's push, which profiles may notify, the push log, script and terminal approvals, answering off-network. This device's only. */
    @DeviceLocal
    val push4: dev.hermeskotlin.core.push4.Push4Settings = dev.hermeskotlin.core.push4.Push4Settings(),
    // --- Talk on the watch, round 4 (core/wear/WatchReplyRoute.kt, ui voice/TalkWatch4Replies.kt) ---
    /**
     * With a watch paired, a reply is read on whichever of the phone or the watch alone has earphones connected: a
     * watch request's on the phone, a phone Talk request's on the watch; with both or neither, where it was asked. Off
     * by default until it has run on the watch: replies stay where they're read today.
     */
    @PhoneOnly
    val readRepliesByEarphones: Boolean = false,
    /**
     * The paired watch listens for the wake phrases (wakePhrases) in a short window when Luna comes to the front on it
     * or its screen turns on over Luna, with its own on-device recognizer (talkwatch4, wearApp WatchWake.kt). Off by
     * default; listening with Luna out of view is a second switch on the watch.
     */
    @PhoneOnly
    val watchWakePhrase: Boolean = false,
    /** Generative cards in replies (uicards4) (UiCards4Settings.kt). */
    val uiCards4: UiCards4Settings = UiCards4Settings(),
    /** Getting around chats (chatnav4, ChatNav4Settings.kt): its gestures and model calls are off until turned on. */
    val chatNav4: ChatNav4Settings = ChatNav4Settings(),
    // --- spoken4 (round 4) ---
    /** Spoken prefixes, the pause after you stop playback, the go-ahead before effects, the Listening list's speeds (Spoken4Settings.kt). */
    val spoken4: Spoken4Settings = Spoken4Settings(),
    @DeviceLocal
    val look4: dev.hermeskotlin.core.look4.Look4Settings = dev.hermeskotlin.core.look4.Look4Settings(),
    // --- handsfree4 (round 4) ---
    /** Hands-free calls: the own-voice gate, room asides, quiet notifications, the 'mm-hm', the memory review (Handsfree4Settings.kt). All off. */
    val handsfree4: Handsfree4Settings = Handsfree4Settings(),
    /** Listening engines (listen4): the keyword model for the wake phrase, voice-chat commands, other apps' audio; all off (Listen4Settings.kt). */
    @PhoneOnly
    val listen4: Listen4Settings = Listen4Settings(),
    /** Screen control for the agent, all off: Settings › Phone › Screen control (core/phonecontrol4). This device's only. */
    @DeviceLocal
    val phoneControl4: dev.hermeskotlin.core.phonecontrol4.PhoneControl4Settings = dev.hermeskotlin.core.phonecontrol4.PhoneControl4Settings(),
    /** The anti-theft tools (phonetools4, core/phonetools4/AntiTheft.kt): not armed, SIM watch off. This device's only. */
    @DeviceLocal
    val phoneTools4: dev.hermeskotlin.core.phonetools4.PhoneTools4Settings = dev.hermeskotlin.core.phonetools4.PhoneTools4Settings(),
    /** The agent's browser docked beside the chat (browser4, core/browser4/BrowserDockSettings.kt). This device's only. */
    @DeviceLocal
    val browserDock: dev.hermeskotlin.core.browser4.BrowserDockSettings = dev.hermeskotlin.core.browser4.BrowserDockSettings(),
    // --- composer4 (round 4) ---
    /** The desk screen's glance from Hermes and opening it on charge; both off (core/composer4/DeskGlance.kt). */
    @DeviceLocal
    val composer4: dev.hermeskotlin.core.composer4.Composer4Settings = dev.hermeskotlin.core.composer4.Composer4Settings(),
    // --- kokoro4 (round 4) ---
    /**
     * This device made its one-time move from Hermes's voice to This phone (Kokoro4PhoneVoice.kt), so a later pick of
     * Hermes stays. This device's only.
     */
    @DeviceLocal
    val kokoro4PhoneVoiceSet: Boolean = false,
    /**
     * desktop4: the notes vault's folder on the gateway, and Hermes running commands on this computer (desktop app; off,
     * and then only in chats linked to it, each command asked first). This device's only (core/desktop4).
     */
    @DeviceLocal
    val desktop4: dev.hermeskotlin.core.desktop4.Desktop4Settings = dev.hermeskotlin.core.desktop4.Desktop4Settings(),
)

/** Where [AppSettings.lastProjects] keeps [gateway]'s project for [profile] (null: the launch profile). */
fun lastProjectKey(gateway: GatewayUrl, profile: String?): String = gateway.value + (profile?.let { "#$it" } ?: "")

/** The folder a new chat on [gateway] and [profile] starts in: the last one's project, while [AppSettings.useLastProject] is on. */
fun AppSettings.startProject(gateway: GatewayUrl, profile: String?): String? =
    if (useLastProject) lastProjects[lastProjectKey(gateway, profile)] else null

/** [folder] (null: no project) is the project the last new chat on [gateway] and [profile] was started in. */
fun AppSettings.withLastProject(gateway: GatewayUrl, profile: String?, folder: String?): AppSettings {
    val key = lastProjectKey(gateway, profile)
    return copy(lastProjects = if (folder == null) lastProjects - key else lastProjects + (key to folder))
}

/** What the sidebar shows when [picked] is the side last picked with its switch: [AppSettings.sidebarView] while the switch is off. */
fun AppSettings.sidebarMode(picked: SidebarMode): SidebarMode = if (sidebarModeSwitch) picked else sidebarView

/** Whether the sidebar has the button for its page [name] (`SidebarPage.name`): the section is on and the page isn't hidden. */
fun AppSettings.showsSidebarPage(name: String): Boolean = sidebarNav && name !in sidebarNavHidden

/** [name]'s button (`SidebarPage.name`) shown or hidden in the sidebar's pages. */
fun AppSettings.withSidebarPage(name: String, shown: Boolean): AppSettings =
    copy(sidebarNavHidden = if (shown) sidebarNavHidden - name else (sidebarNavHidden + name).distinct())

/**
 * The instruction a new chat starts with: [AppSettings.startInstruction] trimmed, then the mood-tag hint and the
 * reply-length line while they're on; null when there's none or the settings aren't read yet.
 */
fun SettingsStore.startInstruction(): String? =
    withReplyLength(settings.value?.let { withVoiceMoodHint(it.startInstruction.trim(), it.voiceMoodTags) })

/**
 * Holds [AppSettings]: null until the stored copy is read, so the first frame can wait for the
 * right theme instead of flashing the wrong one. Changes apply at once and are saved behind.
 */
class SettingsStore(private val store: KeyValueStore, private val scope: CoroutineScope) {

    private val _settings = MutableStateFlow<AppSettings?>(null)
    val settings: StateFlow<AppSettings?> = _settings.asStateFlow()

    private val writes = Mutex()

    init {
        scope.launch {
            val stored = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(AppSettings.serializer(), it) }.getOrNull() }
            // Luna's look, once, for stored settings still on the old default one (LunaLookMigration.kt).
            val start = stored?.let(::lunaMigrateLook) ?: AppSettings()
            // An update made before the read finished wins over the stored copy.
            if (_settings.compareAndSet(null, start) && stored != null && start != stored) {
                writes.withLock { if (_settings.value == start) store.put(KEY, HermesJson.encodeToString(AppSettings.serializer(), start)) }
            }
        }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = _settings.updateAndGet { transform(it ?: AppSettings()) } ?: return
        scope.launch {
            writes.withLock {
                // Only the newest value matters if several writes queue up.
                // Whatever is written was chosen in Luna's look: the move from the old defaults never applies to it.
                if (_settings.value == next) store.put(KEY, HermesJson.encodeToString(AppSettings.serializer(), next.copy(lunaLookMigrated = true)))
            }
        }
    }

    private companion object {
        const val KEY = "settings.v1"
    }
}
