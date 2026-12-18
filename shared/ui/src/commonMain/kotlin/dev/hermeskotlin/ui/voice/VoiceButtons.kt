package dev.hermeskotlin.ui.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** The earphones', the car's or a headset's buttons that work the voice chat. */
enum class VoiceKey {
    /** Play, Pause, Play/Pause and a wired headset's hook: one button. */
    PlayPause,
    Next,
    Stop,
}

/** What one press does. */
internal enum class VoicePress {
    /** No voice on: start it, as the chat's voice button does. */
    Start,
    /** Push to talk or Talk: its button ([VoiceController.talk]). */
    Talk,
    /** Hands-free and it has heard you: send what you said now. */
    Send,
    /** Over a reply: skip it. */
    Skip,
    /** Any other voice on: end it. */
    End,
    /** Not the chat's: the button goes where it would have gone (the music app). */
    None,
}

/**
 * What [key] does to [chat]. [canStart]: a chat is on screen to start voice in. [reading]: Read aloud is reading, and
 * keeps the button while nothing else is on.
 */
internal fun voicePress(key: VoiceKey, chat: VoiceChatState, canStart: Boolean, reading: Boolean = false): VoicePress = when {
    chat.phase == VoicePhase.Off -> if (key == VoiceKey.PlayPause && canStart && !reading) VoicePress.Start else VoicePress.None
    key == VoiceKey.Stop -> VoicePress.End
    key == VoiceKey.Next -> if (!chat.live && chat.phase == VoicePhase.Speaking) VoicePress.Skip else VoicePress.None
    chat.pressToTalk -> VoicePress.Talk
    canSendNow(chat) -> VoicePress.Send
    !chat.live && chat.phase == VoicePhase.Speaking -> VoicePress.Skip
    chat.phase == VoicePhase.Connecting -> VoicePress.None
    else -> VoicePress.End
}

/**
 * The earphones' and the car's buttons for the chat's voice. The chat screen binds its controller while it shows
 * ([bind]); the platform tells each key event ([press]): the activity's own keys while Luna is in front, and its
 * media session ([voiceOn]) while the voice is on, out of sight or with the screen locked too.
 *
 * A press is one press however it's told: its down and up, the repeats while held, or the same event from both the
 * activity and the session. Each is known by its device and the time it went down. Main thread only.
 */
object VoiceButton {
    private class Target(val owner: Any, val voice: VoiceController, val start: () -> Unit)

    private val targets = MutableStateFlow<List<Target>>(emptyList())

    /** Presses acted on, by device and the time they went down; their ups and repeats are theirs too. */
    private val acted = ArrayDeque<Pair<Int, Long>>()

    /** [voice] is the chat's on screen; [start] starts it as the chat's voice button does. */
    fun bind(owner: Any, voice: VoiceController, start: () -> Unit) {
        targets.value = targets.value.filterNot { it.owner === owner } + Target(owner, voice, start)
    }

    fun unbind(owner: Any) {
        targets.value = targets.value.filterNot { it.owner === owner }
    }

    /** The bound chat has voice on: the media session holds the buttons meanwhile, out of sight too. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val voiceOn: Flow<Boolean> = targets.flatMapLatest { all ->
        all.lastOrNull()?.voice?.chat?.map { it.phase != VoicePhase.Off } ?: flowOf(false)
    }

    /** The bound chat waits for its Talk press (push to talk or Talk, at Ready): Look to talk arms its camera then. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val waitingToTalk: Flow<Boolean> = targets.flatMapLatest { all ->
        all.lastOrNull()?.voice?.chat?.map { it.phase != VoicePhase.Off && it.pressToTalk && it.waitingToTalk } ?: flowOf(false)
    }

    /** A chat is on screen to take a gesture. */
    val bound: Boolean get() = targets.value.isNotEmpty()

    /** The bound chat's voice and how it starts, for the watch's remote (Wear3PttRemote); null when none is bound. */
    internal fun boundVoice(): Pair<VoiceController, () -> Unit>? = targets.value.lastOrNull()?.let { it.voice to it.start }

    /**
     * A hands-free gesture (looking at the phone, a shake): Talk where the bound chat waits for it, or a voice chat
     * where none is on (not when [talkOnly]); false when it did nothing, so hands-free listening isn't cut short.
     * Main thread.
     */
    fun gesture(talkOnly: Boolean = false): Boolean {
        val target = targets.value.lastOrNull() ?: return false
        val chat = target.voice.chat.value
        when {
            chat.phase == VoicePhase.Off && !talkOnly -> target.start()
            chat.pressToTalk && chat.waitingToTalk -> target.voice.talk()
            else -> return false
        }
        return true
    }

    /**
     * One [key] event: [down] or up, [repeat] while held, [downTime] when its press went down, from [device]. True when
     * it's the chat's (taken), false to let it go on where it would have gone. [inFront]: told by the activity, so a
     * press may start voice; the media session's never does.
     */
    fun press(key: VoiceKey, down: Boolean, repeat: Int, downTime: Long, device: Int, inFront: Boolean = true): Boolean {
        val target = targets.value.lastOrNull() ?: return false
        return pressFor(target.voice, target.start, key, down, repeat, downTime, device, canStart = inFront)
    }

    /**
     * [press] for [voice], bound or not (the Talk the earphones start out of view, TalkHeadsetBackground), sharing what
     * counts as one press with the bound chat's. [start] starts its voice where [canStart].
     */
    internal fun pressFor(
        voice: VoiceController,
        start: () -> Unit,
        key: VoiceKey,
        down: Boolean,
        repeat: Int,
        downTime: Long,
        device: Int,
        canStart: Boolean,
    ): Boolean {
        val id = device to downTime
        // A press's up and its repeats follow its down: taken if that was.
        if (!down || repeat > 0 || id in acted) return id in acted
        val action = voicePress(key, voice.chat.value, canStart = canStart, reading = voice.reading.value.key != null)
        if (action == VoicePress.None) return false
        markActed(id)
        when (action) {
            VoicePress.Start -> start()
            VoicePress.Talk -> voice.talk()
            VoicePress.Send -> voice.sendNow()
            VoicePress.Skip -> voice.skipSpeech()
            VoicePress.End -> voice.end()
            VoicePress.None -> Unit
        }
        return true
    }

    /** Whether the press [device] put down at [downTime] was acted on already (its up, its repeats, told twice). */
    internal fun alreadyActed(downTime: Long, device: Int): Boolean = (device to downTime) in acted

    /** The press [id] was acted on: its up, repeats and a second telling are taken, and do nothing more. */
    internal fun markActed(id: Pair<Int, Long>) {
        acted.addLast(id)
        while (acted.size > MAX_REMEMBERED) acted.removeFirst()
    }

    /** For tests: forgets every binding and press. */
    internal fun reset() {
        targets.value = emptyList()
        acted.clear()
    }

    private const val MAX_REMEMBERED = 32
}

/** Binds [voice] to the earphones' and the car's buttons while this composable shows; [start] starts a voice chat. */
@Composable
internal fun VoiceButtonBinding(voice: VoiceController, start: () -> Unit) {
    val starting by rememberUpdatedState(start)
    DisposableEffect(voice) {
        val owner = Any()
        VoiceButton.bind(owner, voice) { starting() }
        onDispose { VoiceButton.unbind(owner) }
    }
}
