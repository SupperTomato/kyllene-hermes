package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.LiveCalls3Settings
import dev.hermeskotlin.core.settings.RunningSend
import dev.hermeskotlin.core.voice.LiveCallSummary
import dev.hermeskotlin.wearlink.LiveSilence
import dev.hermeskotlin.wearlink.liveSilenceSeconds

/*
 * Live calls, round 3: what a call adds to its panel and screen, and the small pure parts LiveConversation runs on
 * its poll (timed captions, the still-there check, standby). Each feature's own file says where it comes from.
 */

/** What round 3 adds to the voice chat's state ([VoiceChatState.calls3]). */
data class LiveCalls3View(
    /** The voice's words of this turn, revealed as they're heard ([LiveCaptionTimeline]); null outside a live call. */
    val voiceCaption: TimedCaption? = null,
    /** The paid voice connection is closed while only Hermes works; speaking or a tap wakes it ([LiveStandby]). */
    val standby: Boolean = false,
    /** A phone call has the audio: the chat is paused until it ends (PhoneCallPause). */
    val otherCall: Boolean = false,
    /** The call's tasks, when each request runs as its own (LiveTaskDesk). */
    val tasks: List<LiveTaskView> = emptyList(),
    /** The last live call's summary, shown after it ends until dismissed or the next chat starts. */
    val summary: LiveCallSummary? = null,
    /** A chained chat didn't start: which part failed its check (VoicePreflight). */
    val preflightFailed: String? = null,
    /** When the live call started (epoch seconds): what its replies show on the call screen is from then on. */
    val startedAt: Long? = null,
) {
    /** What stays once the chat has ended: the summary and a failed check, until dismissed. */
    fun afterChat(): LiveCalls3View = LiveCalls3View(summary = summary, preflightFailed = preflightFailed)
}

/** One task of a call, as the screen lists it. */
data class LiveTaskView(val name: String, val running: Boolean, val tool: String? = null, val failed: Boolean = false)

/** The voice's words of one turn: [revealed] of [text] have been heard; [cut]: a barge-in left the rest unsaid. */
data class TimedCaption(val text: String, val revealed: Int, val cut: Boolean = false) {
    val heard: String get() = text.take(revealed.coerceIn(0, text.length))

    /** What the voice never got to say after a barge-in; null when it isn't cut. */
    val unsaid: String? get() = if (cut && revealed < text.length) text.substring(revealed.coerceAtLeast(0)) else null

    /** The sentences heard to their end: what a screen reader is told, a sentence at a time. */
    val finishedSentences: String
        get() {
            val heard = heard
            val end = heard.indexOfLast { it == '.' || it == '!' || it == '?' || it == '…' }
            return if (end < 0) "" else heard.substring(0, end + 1).trim()
        }

    /** The sentence being said now, from its start: what the call's notification shows. */
    val currentPhrase: String
        get() {
            val heard = heard.trimEnd()
            if (heard.isEmpty()) return ""
            val body = heard.dropLastWhile { it == '.' || it == '!' || it == '?' || it == '…' }
            val start = body.indexOfLast { it == '.' || it == '!' || it == '?' || it == '…' || it == '\n' }
            return heard.substring(start + 1).trim()
        }
}

/** One call's round-3 settings, read as it starts; the defaults are the behaviour before round 3. */
internal data class LiveCalls3Call(
    /** Hang up after this many minutes, warned a minute before; 0 never. */
    val capMinutes: Int = 0,
    /** The price of a minute for the summary; null: the engine's estimate. */
    val usdPerMinute: Double? = null,
    /** A request handed over while Hermes works on the last: [RunningSend.StopAndSend] stops it, as before. */
    val followUps: RunningSend = RunningSend.StopAndSend,
    /** Seconds the voice waits after asking if you're still there; 0 hangs up without asking. */
    val stillThereSeconds: Int = 0,
    /** Seconds of quiet with only Hermes working before standby; 0 never. */
    val standbySeconds: Int = 0,
    /** A sound when the connection drops and when it's back. */
    val linkSounds: Boolean = false,
)

/** [settings] for one call; null (a caller without settings): the behaviour before round 3. */
internal fun LiveCalls3Settings?.forCall(): LiveCalls3Call = if (this == null) LiveCalls3Call() else LiveCalls3Call(
    capMinutes = capMinutes.coerceAtLeast(0),
    usdPerMinute = usdPerMinute?.takeIf { it >= 0 && it.isFinite() },
    followUps = followUps,
    stillThereSeconds = stillThereSeconds.coerceAtLeast(0),
    standbySeconds = standbySeconds.coerceAtLeast(0),
    linkSounds = linkSounds,
)

/**
 * Captions timed to the audio (R3-21-1), after hermes-next-android's CaptionTimeline (MIT, zimza1abim @6874eeb): each
 * character of the voice's words gets an estimated moment in its speech from a weight per character, and only what
 * the audio has reached is shown. WebRTC plays the voice itself, so the time heard is the time the voice has been
 * sounding ([tick] with `speaking`), not played samples. Someone talking over it ([user]) while words are still due
 * marks the rest as cut off; a turn that went quiet on its own shows its last words, which an estimate running slow
 * would otherwise hold back.
 */
internal class LiveCaptionTimeline(
    private val msPerWeight: Float = 62f,
    /** How long the voice may be quiet before its turn counts as said in full, no one having cut in. */
    private val settleMs: Long = 1_500L,
) {
    private val text = StringBuilder()
    private val weights = ArrayList<Float>().apply { add(0f) }
    private var heardMs = 0f
    private var quietMs = 0L
    private var sounded = false
    private var cut: Int? = null
    private var full = false
    /** The person spoke since the voice's last words: its next words begin a new turn. */
    private var turnOver = false

    /** The voice's next words. */
    fun voice(chunk: String) {
        if (chunk.isEmpty()) return
        if (turnOver || cut != null) begin()
        for (ch in chunk) {
            text.append(ch)
            weights.add(weights.last() + weight(ch))
        }
        full = false
        quietMs = 0
    }

    /** The person's words: a barge-in when the voice still had words due. */
    fun user() {
        if (text.isEmpty() || turnOver) {
            turnOver = true
            return
        }
        val shown = revealed()
        if (cut == null && !full && shown < text.length && sounded) cut = shown
        turnOver = true
    }

    /** [ms] went by, the voice [speaking] or not. */
    fun tick(speaking: Boolean, ms: Long) {
        if (speaking) {
            sounded = true
            heardMs += ms
            quietMs = 0
        } else if (sounded && text.isNotEmpty() && cut == null) {
            quietMs += ms
            if (quietMs >= settleMs) full = true
        }
    }

    fun view(): TimedCaption? {
        if (text.isEmpty()) return null
        val now = text.toString()
        val cutAt = cut
        return when {
            cutAt != null -> TimedCaption(now, cutAt, cut = true)
            full -> TimedCaption(now, now.length)
            else -> TimedCaption(now, revealed())
        }
    }

    private fun begin() {
        text.setLength(0)
        weights.clear()
        weights.add(0f)
        heardMs = 0f
        quietMs = 0
        sounded = false
        cut = null
        full = false
        turnOver = false
    }

    /** Characters whose sound has started; strictly before the time heard, so nothing shows before the voice does. */
    private fun revealed(): Int {
        var n = 0
        while (n < text.length && weights[n] * msPerWeight < heardMs) n++
        // A word shows whole once it has begun.
        while (n in 1 until text.length && !text[n].isWhitespace() && !text[n - 1].isWhitespace()) n++
        return n
    }

    private fun weight(ch: Char): Float = when {
        ch.code in 0x3040..0x30FF || ch.code in 0x4E00..0x9FFF || ch.code in 0xAC00..0xD7A3 -> 3f
        ch.isLetter() -> 1f
        ch.isDigit() -> 1.8f
        ch == ',' || ch == ';' || ch == ':' -> 3f
        ch == '.' || ch == '!' || ch == '?' -> 5f
        ch.isWhitespace() -> 0.6f
        else -> 0f
    }
}

/**
 * The spoken "Are you still there?" before a quiet call hangs up (R3-22-4), after hermsy's QuietWatch (MIT, illBytes
 * @7cce448): when the call's silence runs out the voice asks first, and the call hangs up after a short goodbye only
 * when [seconds] more go by with no answer. The give-up counts as the silence does: never while Hermes works or the
 * voice speaks. Anything the person says puts it back.
 */
internal class LiveStillThere(seconds: Int, now: () -> Long) {
    private val giveUp = liveSilenceSeconds(seconds.takeIf { it > 0 })?.let { LiveSilence(it, now) }

    /** The check-in is on. */
    val enabled: Boolean get() = giveUp != null

    /** The voice asked, and nothing has been heard from them since. */
    var asked: Boolean = false
        private set

    /** The goodbye is being said; the call ends after it. */
    var leaving: Boolean = false
        private set

    fun ask() {
        asked = true
        giveUp?.start()
        giveUp?.activity()
    }

    /** They spoke, or tapped: they're there. */
    fun heard() {
        if (!leaving) asked = false
    }

    /** One look while asked; true once the give-up has run out: time for the goodbye (once). */
    fun sample(playing: Boolean, micLevel: Float, muted: Boolean, working: Boolean, linked: Boolean): Boolean {
        val watch = giveUp ?: return false
        if (!asked || leaving) return false
        if (watch.sample(playing, micLevel, muted, working, linked)) {
            leaving = true
            return true
        }
        return false
    }
}

/**
 * When a live call goes on standby (R3-14-2, R3-13-8): after bento's AssistantCall (MIT, charlesnchr @5e8f42a:
 * standbyAfter, idleWhileHermesWorks, wakeLevel) and Hermes Live's on-demand sessions (MIT: idleCloseMs). Only while
 * Hermes is working and nothing is left for the voice: nobody speaking for [afterMs], no question waiting, no reply
 * being said. It never goes mid-turn, mid-speech, or right after coming back.
 */
internal class LiveStandby(private val afterMs: Long, private val now: () -> Long) {
    private var quietSince: Long? = null
    private var notBefore = 0L

    val enabled: Boolean get() = afterMs > 0

    /** One look; true when the call should go on standby now. */
    fun sample(speaking: Boolean, micLevel: Float, working: Boolean, asking: Boolean, linked: Boolean): Boolean {
        if (!enabled) return false
        val t = now()
        val quiet = !speaking && micLevel < WAKE_LEVEL && working && !asking && linked
        if (!quiet) {
            quietSince = null
            return false
        }
        val since = quietSince ?: t.also { quietSince = it }
        return t >= notBefore && t - since >= afterMs
    }

    /** The call came back: it stays up a while before it may go again. */
    fun woke() {
        quietSince = null
        notBefore = now() + afterMs.coerceAtLeast(MIN_UP_MS)
    }

    companion object {
        /** The microphone level that wakes a call on standby, and that counts as someone speaking. */
        const val WAKE_LEVEL = 0.05f
        const val MIN_UP_MS = 10_000L
    }
}

/** What a call on standby is woken by. */
internal enum class LiveWake { Speech, Result, Question, Tap }

/**
 * Told to the new session after standby; for the model, so in English. [words]: what the person said to wake it, as
 * transcribed; [why]: what woke it.
 */
internal fun liveStandbyNote(words: String?, why: LiveWake): String {
    val head = "[This call was on standby to save cost while Hermes worked; this is a new session for the same call, with " +
        "the conversation so far in your history."
    val tail = when (why) {
        LiveWake.Result -> " Hermes has finished: its result follows. Tell the user in your own words.]"
        LiveWake.Question -> " Hermes needs an answer from the user: it follows.]"
        LiveWake.Tap -> " The user tapped to come back. Say in a few words that you're here; Hermes is still working.]"
        LiveWake.Speech -> if (words.isNullOrBlank()) {
            " The user started speaking but the words weren't caught. Ask them to say it again.]"
        } else {
            val quoted = words.trim().take(1_200).replace('"', '\'').replace('[', '(').replace(']', ')')
            "] [The user just said this, as transcribed (it may have small mistakes): \"$quoted\". Answer it now; don't repeat it back.]"
        }
    }
    return head + tail
}

/**
 * The line a call's notification shows (R3-4-2), after murmur's Saying.fit (MIT, getumbrel @6445b54): the voice's
 * phrase from its start, or the end of what you said, trimmed at a word to [max] characters, never splitting a letter.
 */
internal fun liveCaptionFit(text: String, yours: Boolean, max: Int = LIVE_NOTICE_CAPTION_CHARS): String? {
    val clean = text.replace(Regex("""\s+"""), " ").trim()
    if (clean.isEmpty()) return null
    if (clean.length <= max) return clean
    var part = clean
    while (' ' in part) {
        part = if (yours) part.substringAfter(' ') else part.substringBeforeLast(' ')
        val line = if (yours) "… $part" else "$part…"
        if (line.length <= max) return line
    }
    // One word wider than the line: cut by characters, keeping surrogate pairs whole.
    val room = max - 1
    return if (yours) {
        var from = part.length - room
        if (from in 1 until part.length && part[from].isLowSurrogate()) from++
        "…" + part.substring(from.coerceAtLeast(0))
    } else {
        var to = room
        if (to in 1 until part.length && part[to].isLowSurrogate()) to--
        part.substring(0, to.coerceAtMost(part.length)) + "…"
    }
}

/**
 * The line the call's notification shows for [voice] now: the voice's phrase as it's heard (a live call's timed
 * caption, or the chained chat's reply), or the end of what you're saying; null when nobody is.
 */
internal fun voiceCallCaption(voice: VoiceChatState): String? = when {
    voice.muted || voice.calls3.otherCall -> null
    voice.phase == VoicePhase.Speaking -> {
        val timed = voice.calls3.voiceCaption
        val phrase = timed?.currentPhrase?.takeIf { it.isNotBlank() } ?: voice.caption.takeIf { voice.captionIsVoice }
        phrase?.let { liveCaptionFit(it, yours = false) }
    }
    voice.phase == VoicePhase.Listening && !voice.captionIsVoice -> voice.caption?.let { liveCaptionFit(it, yours = true) }
    else -> null
}

/** About what fits one line of a call notification on a phone held upright. */
internal const val LIVE_NOTICE_CAPTION_CHARS = 60
