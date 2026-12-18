package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.chat.ReplyReaction
import androidx.compose.foundation.text.input.TextFieldState
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.ControlAction
import dev.hermeskotlin.core.chat.ConnectionRequest
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.chat.SessionControl
import dev.hermeskotlin.core.chat.TodoList
import dev.hermeskotlin.core.media.LinkPreview
import dev.hermeskotlin.core.media.PlaySource
import dev.hermeskotlin.core.settings.RunningSend
import dev.hermeskotlin.core.slash.SlashSuggestion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject

private val DefaultRunningSend: StateFlow<RunningSend> = MutableStateFlow(RunningSend.Steer).asStateFlow()

/**
 * What the chat's layout ([ChatView]) asks of whatever runs the chat: [ChatViewModel] in the app,
 * sample data in previews.
 */
interface ChatActions {
    /** What's being typed. */
    val composer: TextFieldState

    /**
     * Sends the composer. Mid-turn it goes the way [mode] says (steered in, queued, or sent after a stop),
     * or as [runningSend] says when no mode was picked for this message.
     */
    fun send(mode: RunningSend? = null)

    /** What Send does while a reply runs, from Settings. */
    val runningSend: StateFlow<RunningSend> get() = DefaultRunningSend

    /**
     * Sends [text] as a prompt of its own, leaving the composer and its files as they are (the desktop's quick
     * entry). Mid-turn it steers, or queues when Send would stop the reply.
     */
    fun sendPrompt(text: String) {}

    fun reactToReply(key: String, reaction: ReplyReaction) {}

    /** Sets or takes off [emoji] as the reaction on reply [key] (composer3's reaction sheet); no follow-up goes with it. */
    fun reactWithEmoji(key: String, emoji: String) {}

    fun interrupt()

    fun removeAttachment(id: String)

    /** Adds a comment on [anchor]'s selection to the next send; returns its id. */
    fun addComment(source: CommentSource, anchor: SelectionAnchor): Long

    fun removeComment(id: Long)

    /** Asks the agent to explain the selection: at once when nothing else waits to go out, else as a comment. */
    fun explain(source: CommentSource, anchor: SelectionAnchor)

    fun canAskAside(): Boolean = composer.text.isEmpty()

    /** Starts a `/btw` side question about the selection in the composer. */
    fun askAside(source: CommentSource, anchor: SelectionAnchor)

    fun answerConnection(request: ConnectionRequest, name: String?, allow: Boolean, values: Map<String, String>)
    /** Quotes the finished reply identified by [key] above the composer. */
    fun replyTo(key: String, text: String) {}

    fun answer(request: InputRequest, result: JsonObject)

    fun pickSuggestion(suggestion: SlashSuggestion)

    /** Puts the suggested next message in the composer, to look over and send. */
    fun useSuggestedReply(reply: SuggestedReply) {}

    /** Closes the suggested next message. */
    fun dismissSuggestedReply() {}

    /** Already loaded bytes for the first frame of a gallery returning to the screen. */
    fun cachedMedia(source: String): ByteArray? = null

    /** The bytes behind a picture or file in the chat, or null when it can't be had. */
    suspend fun loadMedia(source: String): ByteArray?

    /** How to play a clip the chat shows; null where the chat doesn't play audio and video. */
    val mediaSource: (suspend (String) -> PlaySource)? get() = null
    val mediaThumbnailSource: (suspend (String) -> PlaySource)? get() = null

    /**
     * A clip is about to play: the chat's own voice stops for it. False keeps it from starting, while a voice
     * chat has the microphone open.
     */
    fun mediaStarting(): Boolean = true

    /** Webpage metadata and thumbnail, or null when unavailable. */
    suspend fun loadLinkPreview(url: String): LinkPreview? = null

    fun stopSubagent(subagentId: String)

    /** Steers a running subagent; throws the gateway's refusal. False when the chat isn't attached. */
    suspend fun steerSubagent(subagentId: String, text: String): Boolean = false

    /** A running subagent's latest output, or null when it can't be read. */
    suspend fun tailSubagent(subagentId: String): dev.hermeskotlin.core.admin.SubagentTail? = null

    /**
     * `/undo`: takes the last prompt and its reply off the chat and puts the prompt back in the composer.
     * Does nothing unless prompt [key] is still the last one and the chat [can change][canChangeChat].
     */
    fun editLastPrompt(key: String)

    /** Copies the chat up to message [key] into a new chat (`session.branch`) and opens it, if it [can change][canChangeChat]. */
    fun branchFrom(key: String)

    /** Drops reply [key] and everything after it and sends the prompt it answered again, if the chat [can change][canChangeChat]. */
    fun regenerate(key: String)

    /**
     * Puts prompt [key] in the composer to change it; the next send replaces it and everything after it.
     * What was being typed waits and comes back when the edit is sent or [cancelled][cancelEdit].
     */
    fun startEdit(key: String)

    /**
     * Puts prompt [key], still queued behind the running turn, in the composer to change it; the next send changes it
     * where it waits, cutting nothing. Only where the gateway [offers that][dev.hermeskotlin.core.chat.canEditQueued].
     */
    fun startQueuedEdit(key: String) {}

    /**
     * Hands prompt [key], still queued behind the running turn, to that turn now (`prompt.steer_queued`): it's read
     * after the current step. Only where the gateway [offers that][dev.hermeskotlin.core.chat.canSteerQueued].
     */
    fun steerQueued(key: String) {}

    fun cancelEdit()

    /** Looks in the transcript again for a prompt whose delivery is unknown. */
    fun checkDelivery(key: String)

    /** Sends an unsettled prompt again (the screen warns first when it may already have arrived). */
    fun resend(key: String)

    fun dismissReactionFollowUp(key: String) {}

    /** Takes an unsettled prompt back into the composer to change it. */
    fun editMessage(key: String)

    /** Dismisses the local copy when a standalone thread prompt's delivery could not be confirmed. */
    fun dismissUnconfirmedSend(key: String)

    fun retry()

    /** Loads the page of the conversation before what's shown, as the reader scrolls to the top. */
    fun loadOlder() {}

    /** Every older page, for Find in chat to look through the whole conversation; nothing on a saved copy. */
    fun loadWholeChat() {}

    /** Stops [loadWholeChat]'s pages: the bar it was for closed, or another chat came up. */
    fun stopWholeChat() {}

    /**
     * Runs an action from the goal and loops panel (pause, resume, clear, sub-goal edits) on the open
     * chat. The snapshot it answers with lands in [ChatState.control]; failures show in the sheet.
     */
    fun runControl(action: ControlAction, text: String? = null, index: Int? = null) {}

    fun dismissError()

    /** Hides the gateway notice with [key] (its ×). */
    fun dismissNotice(key: String) {}

    /** Hides the automation strip without stopping the automation. */
    fun dismissControl(control: SessionControl) {}

    /** Hides the last plan without affecting live progress. */
    fun dismissPlan(plan: TodoList) {}

    /** Hides the finished command card the user tapped. */
    fun dismissSideCard(card: ChatMessage.Command) {}

    fun dismissAttachmentError()

    fun skipSpeech()

    /** Sends what the voice chat has heard so far, without waiting for a pause. */
    fun sendVoiceNow() {}

    /** Plays the voice chat's last spoken line again. */
    fun repeatVoice() {}

    /** The voice message recorded in parts over the composer (a long press on the mic); none without a microphone. */
    val voiceDraft: dev.hermeskotlin.ui.voice.VoiceDraftController? get() = null

    /** Opens the voice message panel for this chat, with its kept draft. */
    fun openVoiceDraft() {}

    /** Has the voice message written down, and sends its words as one message. */
    fun sendVoiceDraft() {}

    /** Gateway dictations not written down, offered over the composer with Retry and Delete; none without a store. */
    val dictationClips: dev.hermeskotlin.ui.voice.DictationClipsModel? get() = null

    /** Settings › Voice › Mic gestures: the composer's mic is held to talk, tapped twice for a voice chat. */
    val micGestures: StateFlow<Boolean>? get() = null

    /** The round-4 chat extras: pulling a chat here, Continue, For me, the replay (chatextras4/ChatExtras4.kt). */
    val chatextras4: dev.hermeskotlin.ui.chatextras4.ChatExtras4? get() = null

    /** Round 3's dictation and voice capture (Dictation3Chat.kt); none in tests and previews. */
    val dictation3: Dictation3Chat? get() = null

    /** Ends the dictation running and keeps what was said (a held mic let go). */
    fun finishDictation() {}

    /** Tidy up for what a dictation just wrote into the composer; none where nothing can tidy it. */
    val tidy: dev.hermeskotlin.ui.voice.DictationTidy? get() = null

    /** Has the model tidy the dictated draft in the composer. */
    fun tidyDictation() {}

    fun stopVoiceChat()

    /** Turns the microphone off or on in a GPT-Live call. */
    fun toggleVoiceMute() {}

    /** The voice screen's Hands-free / Push to talk / Talk choice: this chat from its next turn, and the next ones. */
    fun switchVoiceInputMode(mode: dev.hermeskotlin.core.settings.VoiceInputMode) {}

    fun dismissVoiceChatError()

    fun dismissDictationError()

    /** Reads reply [key] aloud with the gateway's voice; [text] is the reply as shown. Another being read stops. */
    fun readAloud(key: String, text: String) {}

    fun stopReading() {}

    fun pauseReading() {}

    fun resumeReading() {}

    fun dismissReadAloudError() {}

    /** Read aloud's player for the chat's mini player (ReadAloudMiniPlayer.kt); null without one. */
    val readAloudPlayer: dev.hermeskotlin.ui.voice.ReadAloudPlayback? get() = null
}

/**
 * Whether editing the last prompt or branching may run now: on a stored chat, while [connected], with no task
 * writing to it and no command still waiting on its answer (a second `/undo` would take another turn).
 * A `/btw` side question doesn't count; it leaves the transcript alone.
 */
internal fun ChatState.canChangeChat(connected: Boolean): Boolean =
    storedSessionId != null && !running && connected &&
        messages.none { it is ChatMessage.Command && it.running && it.taskId == null }
