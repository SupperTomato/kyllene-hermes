package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.SendOutcome
import dev.hermeskotlin.core.voice.LiveTaskChat
import dev.hermeskotlin.core.voice.speakableText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Parallel named Hermes tasks from one live call (R3-14-1, R3-13-3). After bento's AssistantCall and TaskNames (MIT,
 * charlesnchr @5e8f42a) and Hermes Live's AgentDesk and InjectionGate (MIT, mattstyles333 @2c5f4ef). GPT-Live runs on
 * the gateway with one tool, the hand-over, so what a request means is read from the words: each new request starts
 * its own task in its own chat, named by what it's about; "what's running", "how's the X going", "cancel the X",
 * "stop everything" are answered here; a follow-up goes to the task it names, or to the one heard from last. Results
 * are told one at a time, only at a quiet moment, in the order they finish; tones mark a start and a result.
 */

/** What the voice is given by the desk: [commentary] to say, [progress] to know. */
internal interface LiveTaskVoice {
    fun commentary(delegationId: String?, text: String)

    fun progress(delegationId: String?, text: String)

    fun tone(tone: LiveTaskTone)
}

internal enum class LiveTaskTone { Started, Result }

/** What a request handed over asks of the tasks ([liveTaskIntent]). */
internal sealed interface LiveTaskIntent {
    data object List : LiveTaskIntent
    data class Check(val name: String?) : LiveTaskIntent
    data class Cancel(val name: String?) : LiveTaskIntent
    data object CancelAll : LiveTaskIntent
    data object New : LiveTaskIntent
}

private val CANCEL_ALL = Regex("""\b(stop|cancel|kill|abort|end)\b.*\b(everything|all( of)?( the| my)? (tasks|jobs|of them)|all tasks|all jobs)\b""")
private val CANCEL = Regex("""^(please |ok |okay |hey )?(stop|cancel|kill|abort|drop|forget)\b(.*)$""")
private val LIST = Regex("""\b(list|what are|which|any)\b.*\b(tasks|jobs)\b|\bwhat('s| is) (running|going on|in progress)\b|\bhow many (tasks|jobs)\b|\b(tasks|jobs) (status|running)\b""")
private val CHECK = Regex("""\b(how('s| is| are)|status of|check on|update on|progress (on|of)|is (the |my )?.+ (done|finished|ready))\b""")
private val TASK_WORD = Regex("""\b(task|job|that|it|this)\b""")

/** Reads [said] against the tasks' [names]; English only, as the rest of the voice's understanding. */
internal fun liveTaskIntent(said: String, names: List<String>): LiveTaskIntent {
    val text = said.lowercase().replace(Regex("""[^\p{L}\p{N}' ]+"""), " ").replace(Regex("""\s+"""), " ").trim()
    if (names.isEmpty()) return LiveTaskIntent.New
    if (CANCEL_ALL.containsMatchIn(text)) return LiveTaskIntent.CancelAll
    val named = liveTaskNamed(text, names)
    CANCEL.find(text)?.let { match ->
        val rest = match.groupValues[3]
        if (named != null || TASK_WORD.containsMatchIn(rest)) return LiveTaskIntent.Cancel(named)
    }
    if (LIST.containsMatchIn(text)) return LiveTaskIntent.List
    if (CHECK.containsMatchIn(text) && (named != null || TASK_WORD.containsMatchIn(text))) return LiveTaskIntent.Check(named)
    return LiveTaskIntent.New
}

/** The task [text] names by its distinctive words, the one sharing the most; null for none. */
internal fun liveTaskNamed(text: String, names: List<String>): String? {
    val said = LiveTaskNames.distinctive(text)
    if (said.isEmpty()) return null
    return names.map { it to LiveTaskNames.distinctive(it).count { word -> word in said } }
        .filter { it.second > 0 }
        .maxByOrNull { it.second }?.first
}

/** Words that carry on from what was last said: a follow-up, not a new request. */
private val CONTINUES = Regex("""^(also|and|plus|oh and|actually|instead|add|make it|yes|yeah|no|nope|sure|ok|okay|go ahead)\b""")

/** Names for tasks by what they're about, never by number (bento's TaskNames, MIT). */
internal object LiveTaskNames {
    const val MAX_NAME = 40

    private val stop = setOf(
        "a", "an", "the", "to", "of", "for", "in", "on", "at", "with", "from", "by", "about", "into", "and", "or", "but", "so",
        "me", "my", "i", "i'd", "i'm", "we", "our", "us", "you", "your", "it", "its", "it's", "this", "that", "these", "those", "there",
        "is", "are", "was", "be", "been", "am", "do", "does", "did", "can", "could", "would", "will", "should", "shall", "may", "might",
        "what", "what's", "how", "when", "where", "which", "who", "why", "whether", "if", "many", "much", "some", "any", "something",
        "please", "just", "also", "now", "right", "separately", "then", "really", "quite", "very", "one", "more", "thing", "things",
        "think", "find", "out", "look", "up", "tell", "check", "get", "give", "show", "make", "let", "let's", "see", "know", "want",
        "like", "need", "use", "using", "new", "different", "another", "better", "good", "nice", "currently", "current", "still",
        "hermes", "okay", "ok", "yeah", "yes", "no", "hey", "um", "uh", "oh", "well", "actually", "maybe", "because", "them", "they",
        "their", "than", "task", "job", "going", "done", "status", "cancel", "stop",
    )
    private val joins = setOf("in", "on", "for", "with", "from", "of", "to", "a", "an", "the")

    private fun words(text: String) = text.lowercase().split(Regex("""[^\p{L}\p{N}']+""")).map { it.trim('\'') }.filter { it.isNotEmpty() }

    /** Distinctive words: a few letters long and not filler. */
    fun distinctive(text: String) = words(text).filter { it.length >= 4 && it !in stop }.toSet()

    /** Up to three words of what was asked, from its first clause. */
    fun fromRequest(request: String): String {
        val said = request.replace(Regex("""\s+"""), " ").trim()
        val clause = said.split(Regex("""[.?!;:]|,\s+(?:because|since|so|and|but)\b""")).firstOrNull { words(it).any { w -> w !in stop } } ?: said
        val all = clause.split(Regex("""\s+""")).map { it.trim(',', '"', '\'', '(', ')') }.filter { it.isNotEmpty() }
        val picked = ArrayList<String>()
        var named = 0
        for (w in all) {
            val lower = w.lowercase()
            if (lower !in stop) {
                picked += w
                named++
            } else if (lower in joins && named > 0) {
                picked += lower
            }
            if (named == 3) break
        }
        while (picked.isNotEmpty() && picked.last().lowercase() in stop) picked.removeAt(picked.size - 1)
        val name = picked.joinToString(" ").ifEmpty { said.split(Regex("""\s+""")).take(3).joinToString(" ") }
        return tidy(name.replaceFirstChar { it.lowercase() }) ?: "request"
    }

    /** Letters, digits, spaces and a little punctuation; no "task 2"; null when nothing usable is left. */
    fun tidy(name: String?): String? {
        if (name == null) return null
        var text = name.replace(Regex("""[^\p{L}\p{N} '&+-]"""), " ").replace(Regex("""\s+"""), " ").trim()
        text = text.replace(Regex("""^(?:the\s+)?(?:task|session)\b\s*(?:\d+|one|two|three|four|five)?\b\s*""", RegexOption.IGNORE_CASE), "").trim()
        if (text.isEmpty() || text.all { it.isDigit() || it == ' ' }) return null
        if (text.length > MAX_NAME) text = text.take(MAX_NAME).substringBeforeLast(' ').ifEmpty { text.take(MAX_NAME) }
        return text
    }

    /** [given], told apart from [taken] by "again" and a number when another task already has it. */
    fun unique(given: String, taken: Collection<String>): String {
        val used = taken.map { it.lowercase() }.toSet()
        if (given.lowercase() !in used) return given
        var n = 2
        while (true) {
            val suffix = if (n == 2) "again" else "again $n"
            val base = given.take(MAX_NAME - suffix.length - 1).trimEnd()
            val name = "$base $suffix"
            if (name.lowercase() !in used) return name
            n++
        }
    }
}

/** One task of the call. */
private class LiveTask(val name: String, val chat: LiveTaskChat) {
    var job: Job? = null
    var finished = false
    var failed = false
    var tool: String? = null
    /** What it said last, spoken already or waiting. */
    var lastResult: String? = null
    /** It asked something in its chat that waits there. */
    var waiting = false
}

/**
 * The call's tasks: requests the voice hands over go here instead of to the call's own chat. Results wait for a quiet
 * moment ([release]) and go one at a time, in the order they finished.
 */
internal class LiveTaskDesk(
    private val open: () -> LiveTaskChat?,
    private val now: () -> Long,
    /** How long nobody may have spoken before a result is told (Hermes Live's InjectionGate: user 1.2 s). */
    private val quietMs: Long = 1_200L,
) {
    private val tasks = ArrayList<LiveTask>()
    private val ready = ArrayDeque<String>()
    /** The task heard from last (its result or its question): follow-ups go to it. */
    private var lastHeard: LiveTask? = null
    private var lastSound = 0L
    /** Changes as tasks start, work and finish, for the screen. */
    var version = 0
        private set

    val views: List<LiveTaskView> get() = tasks.map { LiveTaskView(it.name, !it.finished, it.tool, it.failed) }

    /** Someone is speaking or the voice is sounding: results wait. */
    fun sound() {
        lastSound = now()
    }

    /** The next result to tell, at a quiet moment; null for none or not yet. */
    fun release(speaking: Boolean, micLevel: Float): String? {
        if (speaking || micLevel >= LiveStandby.WAKE_LEVEL) sound()
        if (ready.isEmpty() || now() - lastSound < quietMs) return null
        lastSound = now()
        return ready.removeFirst()
    }

    /** There's something left to tell: a call on standby comes back for it. */
    val hasResults: Boolean get() = ready.isNotEmpty()

    /** Some task is still working. */
    val working: Boolean get() = tasks.any { !it.finished }

    /** Handles one request the voice handed over as [id], [said] by the person, with the exchange [context]. */
    fun handle(scope: CoroutineScope, id: String, said: String, context: String, voice: LiveTaskVoice) {
        val running = tasks.filter { !it.finished }
        when (val intent = liveTaskIntent(said, tasks.map { it.name })) {
            LiveTaskIntent.List -> voice.commentary(id, listLine())
            is LiveTaskIntent.Check -> {
                val task = find(intent.name) ?: running.singleOrNull() ?: lastHeard
                voice.commentary(id, if (task == null) listLine() else statusLine(task))
            }
            is LiveTaskIntent.Cancel -> {
                val task = find(intent.name) ?: running.singleOrNull()
                if (task == null || task.finished) {
                    voice.commentary(id, if (running.isEmpty()) "No task is running, so there's nothing to cancel." else "Ask which task to cancel: ${names(running)}.")
                } else {
                    cancel(scope, task)
                    voice.commentary(id, "Cancelled the task \"${task.name}\".")
                }
            }
            LiveTaskIntent.CancelAll -> {
                running.forEach { cancel(scope, it) }
                voice.commentary(id, if (running.isEmpty()) "No task is running." else "Cancelled every running task: ${names(running)}.")
            }
            LiveTaskIntent.New -> {
                val lower = said.lowercase().trim()
                val named = liveTaskNamed(lower, tasks.map { it.name })?.let(::find)
                val follows = named ?: lastHeard?.takeIf { CONTINUES.containsMatchIn(lower) }
                if (follows != null) followUp(scope, id, follows, said, context, voice) else start(scope, id, said, context, voice)
            }
        }
    }

    /** The call is over: the tasks' chats are let go; their turns go on, and their replies notify as any chat's. */
    fun close() {
        tasks.forEach {
            it.job?.cancel()
            it.chat.close()
        }
        tasks.clear()
        ready.clear()
    }

    private fun find(name: String?) = name?.let { n -> tasks.lastOrNull { it.name == n } }

    private fun names(list: List<LiveTask>) = list.joinToString(", ") { "\"${it.name}\"" }

    private fun listLine(): String {
        if (tasks.isEmpty()) return "No tasks have been started in this call."
        val running = tasks.filter { !it.finished }
        val done = tasks.filter { it.finished }
        return buildList {
            if (running.isNotEmpty()) add("Running: ${names(running)}.")
            if (done.isNotEmpty()) add("Finished: ${names(done)}.")
        }.joinToString(" ")
    }

    private fun statusLine(task: LiveTask): String = when {
        task.finished && task.failed -> "The task \"${task.name}\" failed."
        task.finished -> "The task \"${task.name}\" is done." + (task.lastResult?.let { " It said: $it" } ?: "")
        task.waiting -> "The task \"${task.name}\" is waiting for an answer in the chat."
        task.tool != null -> "The task \"${task.name}\" is still working: ${task.tool}."
        else -> "The task \"${task.name}\" is still working."
    }

    private fun start(scope: CoroutineScope, id: String, said: String, context: String, voice: LiveTaskVoice) {
        val chat = open()
        if (chat == null) {
            voice.commentary(id, "Hermes couldn't start a new task right now.")
            return
        }
        val task = LiveTask(LiveTaskNames.unique(LiveTaskNames.fromRequest(said), tasks.map { it.name }), chat)
        tasks += task
        version++
        voice.tone(LiveTaskTone.Started)
        voice.commentary(id, "Started a task, \"${task.name}\". Hermes works on it while you talk; its result comes when it's ready.")
        task.job = scope.launch { run(task, said, context, voice) }
    }

    private fun followUp(scope: CoroutineScope, id: String, task: LiveTask, said: String, context: String, voice: LiveTaskVoice) {
        lastHeard = task
        if (!task.finished && task.chat.state.value.running) {
            scope.launch {
                when (task.chat.steer(said)) {
                    SendOutcome.Sent -> voice.commentary(id, "Added that to the task \"${task.name}\".")
                    SendOutcome.Unsettled -> voice.commentary(id, "It isn't confirmed the task \"${task.name}\" got that. Tell the user it may not have arrived.")
                    SendOutcome.NotSent -> voice.commentary(id, "The task \"${task.name}\" couldn't take that now. Ask the user to say it again when it's done.")
                }
            }
            return
        }
        // Done: the same chat carries on with it, as its next turn.
        task.job?.cancel()
        task.finished = false
        task.failed = false
        version++
        voice.tone(LiveTaskTone.Started)
        voice.commentary(id, "Passed that on to the task \"${task.name}\".")
        task.job = scope.launch { run(task, said, context, voice) }
    }

    private fun cancel(scope: CoroutineScope, task: LiveTask) {
        task.job?.cancel()
        task.finished = true
        task.failed = true
        version++
        scope.launch { runCatching { task.chat.stop() } }
    }

    private suspend fun run(task: LiveTask, said: String, context: String, voice: LiveTaskVoice) {
        val before = task.chat.state.value.messages.size
        if (task.chat.send(said, context) == SendOutcome.NotSent) {
            task.finished = true
            task.failed = true
            version++
            ready += "The task \"${task.name}\" couldn't be sent to Hermes."
            return
        }
        withTimeoutOrNull(TURN_START_MS) { task.chat.state.first { it.running } }
        var asked = false
        task.chat.state.first { chat ->
            val tool = chat.messages.drop(before).filterIsInstance<ChatMessage.Assistant>().lastOrNull()?.tools?.lastOrNull { it.running }?.let { it.detail ?: it.name }
            if (tool != task.tool) {
                task.tool = tool
                version++
                if (tool != null) voice.progress(null, "Task \"${task.name}\" is working: $tool. Not done yet.")
            }
            val waiting = chat.inputRequests.isNotEmpty()
            if (waiting != task.waiting) {
                task.waiting = waiting
                version++
            }
            if (waiting && !asked) {
                asked = true
                lastHeard = task
                ready += "The task \"${task.name}\" needs an answer: it's waiting in its chat in the app."
            }
            !chat.running
        }
        val reply = replyAfter(task.chat.state.value, before)
        task.finished = true
        task.tool = null
        task.failed = reply == null
        task.lastResult = reply?.take(RESULT_CHARS)
        version++
        voice.tone(LiveTaskTone.Result)
        ready += if (reply.isNullOrBlank()) "The task \"${task.name}\" finished without a spoken result." else "Result of the task \"${task.name}\": ${reply.take(RESULT_CHARS)}"
        lastHeard = task
    }

    private fun replyAfter(chat: ChatState, before: Int): String? =
        chat.messages.drop(before).filterIsInstance<ChatMessage.Assistant>().joinToString(" ") { speakableText(it.text) }.trim().ifEmpty { null }

    private companion object {
        const val TURN_START_MS = 15_000L
        const val RESULT_CHARS = 1_200
    }
}
