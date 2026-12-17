package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.models.HiddenTurnRunner
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/** Writes one summary: [prompt] in a hidden turn of [profile]'s bot on [model]; the raw answer, or null when none came. */
fun interface ProactiveWriter {
    suspend fun write(profile: String?, prompt: String, model: ProactiveModel): String?
}

/** The writer the app uses: a hidden throwaway session on the gateway, deleted afterwards ([HiddenTurnRunner]). */
class HiddenTurnProactiveWriter(private val runner: HiddenTurnRunner) : ProactiveWriter {
    override suspend fun write(profile: String?, prompt: String, model: ProactiveModel): String? {
        val result = runner.run(profile, model.model, model.provider, prompt, timeoutMs = WRITE_TIMEOUT_MS)
        return result.text.takeIf { result.status == "complete" && result.error == null && it.isNotBlank() }
    }

    private companion object {
        const val WRITE_TIMEOUT_MS = 120_000L
    }
}

/** Reads a chat's newest messages; the gateway's in the app, a fake in tests. */
fun interface ProactiveMessages {
    suspend fun newest(url: GatewayUrl, profile: String?, sessionId: String, limit: Int): List<SessionMessage>?
}

/** Lists a bot's newest chats. */
fun interface ProactiveChats {
    suspend fun newest(url: GatewayUrl, profile: String?, limit: Int): List<SessionSummary>?
}

/** [ProactiveMessages] and [ProactiveChats] over the gateway's REST routes. */
class SessionsProactiveSource(private val sessions: SessionsApi) : ProactiveMessages, ProactiveChats {
    override suspend fun newest(url: GatewayUrl, profile: String?, sessionId: String, limit: Int): List<SessionMessage>? =
        (sessions.messages(url, sessionId, limit = limit, profile = profile, inlineImages = false, includeCompacted = false) as? ApiResult.Success)
            ?.value?.messages

    override suspend fun newest(url: GatewayUrl, profile: String?, limit: Int): List<SessionSummary>? =
        (sessions.list(url, limit = limit, profile = profile) as? ApiResult.Success)?.value?.sessions
}

/** How asking for a recap went. */
sealed interface ProactiveRecapOutcome {
    /** The recap, [fresh] when it was written just now (else it was kept from before). */
    data class Ready(val text: String, val at: Long, val fresh: Boolean) : ProactiveRecapOutcome

    /** Too little in the chat to sum up. */
    data object TooShort : ProactiveRecapOutcome

    /** The messages couldn't be read, or the model gave nothing usable. */
    data object Failed : ProactiveRecapOutcome
}

/** Writes and keeps \"where we left off\" recaps: once per state of a chat (its newest message), on this device. */
class ProactiveRecaps(
    private val store: ProactiveStore,
    private val messages: ProactiveMessages,
    private val writer: ProactiveWriter,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val writing = Mutex()

    /** The recap kept for [chatKey], if it still sums up the chat as [mark] leaves it. */
    suspend fun kept(chatKey: String, mark: String? = null): ProactiveSummary? =
        store.recap(chatKey)?.takeIf { it.text != null && it.prompt == ProactiveRecap.PROMPT_VERSION && (mark == null || it.mark == mark) }

    /**
     * The recap of [sessionId]: the kept one while the chat hasn't moved on, else written now with [model] (a paid
     * turn). One at a time, so two screens asking at once share the first one's answer.
     */
    suspend fun recap(
        url: GatewayUrl,
        profile: String?,
        sessionId: String,
        bot: String,
        today: String,
        model: ProactiveModel,
        stamp: (Double) -> String,
    ): ProactiveRecapOutcome = writing.withLock {
        val chatKey = proactiveChatKey(url.value, profile, sessionId)
        val rows = messages.newest(url, profile, sessionId, MESSAGES_READ) ?: return ProactiveRecapOutcome.Failed
        val material = ProactiveRecap.material(proactiveLines(rows), stamp)
        if (material.count < ProactiveRecap.MIN_MESSAGES) return ProactiveRecapOutcome.TooShort
        kept(chatKey, material.mark)?.let { return ProactiveRecapOutcome.Ready(it.text.orEmpty(), it.at, fresh = false) }
        val answer = writer.write(profile, ProactiveRecap.prompt(bot, today, material.text), model)
        val text = answer?.let { tidyProactiveSummary(it, ProactiveRecap.TEXT_CHARS) } ?: return ProactiveRecapOutcome.Failed
        val at = now()
        store.putRecap(chatKey, ProactiveSummary(text, material.mark, at, at, ProactiveRecap.PROMPT_VERSION))
        ProactiveRecapOutcome.Ready(text, at, fresh = true)
    }

    private companion object {
        const val MESSAGES_READ = 120
    }
}

/** A bot the summary across bots reads: its profile (null for the launch one) and the name to call it by. */
data class ProactiveOverviewSource(val profile: String?, val name: String)

/**
 * The summary across bots: gathers what the chosen bots said in the last [ProactiveOverview.HOURS] hours and what
 * waits on the user, and asks for a few sentences only when that changed and the gap since the last try has passed.
 */
class ProactiveOverviews(
    private val store: ProactiveStore,
    private val chats: ProactiveChats,
    private val messages: ProactiveMessages,
    private val writer: ProactiveWriter,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val writing = Mutex()

    suspend fun kept(url: GatewayUrl): ProactiveSummary? = store.overview(url.value)

    /** Forgets the kept summary: switched off, what it wrote goes too. */
    suspend fun forget(url: GatewayUrl) = store.putOverview(url.value, null)

    /**
     * Writes the summary again when it's due ([ProactiveOverview.stale]); [pressed] is the user asking for a new one.
     * [waiting] is what waits on the user, by profile (blank for the launch one). Gives back what is kept afterwards.
     */
    suspend fun refresh(
        url: GatewayUrl,
        bots: List<ProactiveOverviewSource>,
        waiting: Map<String, List<String>>,
        gapMinutes: Int,
        today: String,
        model: ProactiveModel,
        launchProfile: String?,
        stamp: (Double) -> String,
        pressed: Boolean = false,
    ): ProactiveSummary? = writing.withLock {
        val kept = store.overview(url.value)
        // Within the gap nothing is read either: looking at the list costs nothing.
        val gap = if (pressed) ProactiveOverview.PRESS_SECONDS.toLong() else gapMinutes.coerceAtLeast(1) * 60L
        if (kept != null && now() - kept.tried < gap * 1000) return kept
        val since = now() / 1000.0 - ProactiveOverview.HOURS * 3600
        // The chats that moved within the window, per bot: their ids, sizes and times mark what the summary is of.
        val recent = bots.map { bot -> bot to chats.newest(url, bot.profile, CHATS_READ).orEmpty().filter { (it.activityAt ?: 0.0) >= since } }
        val asks = bots.associateWith { waiting[it.profile.orEmpty()].orEmpty() }
        val mark = proactiveMark(
            recent.joinToString(";") { (bot, list) -> bot.name + list.joinToString(",") { "${it.id}/${it.messageCount}/${it.activityAt}" } } +
                asks.values.flatten().joinToString("|"),
        )
        if (!ProactiveOverview.stale(kept, mark, now(), gapMinutes.coerceAtLeast(1) * 60L, pressed)) return kept
        val parts = recent.map { (bot, list) ->
            val said = list.take(CHATS_PER_BOT).flatMap { chat ->
                val title = chat.displayTitle
                proactiveLines(messages.newest(url, bot.profile, chat.id, LINES_PER_CHAT).orEmpty()).map { line ->
                    "[${line.at?.let(stamp) ?: "?"}] ($title) ${if (line.owner) "Owner" else "Bot"}: ${clip(line.text.squeezed(), LINE_CHARS)}"
                }
            }
            ProactiveOverviewBot(bot.name, said, asks[bot].orEmpty())
        }
        val material = ProactiveOverview.material(parts)
        val at = now()
        val next = if (material.isBlank()) {
            ProactiveSummary(text = null, mark = mark, at = at, tried = at, prompt = ProactiveOverview.PROMPT_VERSION)
        } else {
            val profile = bots.firstOrNull()?.profile ?: launchProfile
            val text = writer.write(profile, ProactiveOverview.prompt(today, material), model)
                ?.let { tidyProactiveSummary(it, ProactiveOverview.TEXT_CHARS) }
            if (text == null) {
                (kept ?: ProactiveSummary()).copy(tried = at, problem = true)
            } else {
                ProactiveSummary(text, mark, at, at, ProactiveOverview.PROMPT_VERSION)
            }
        }
        store.putOverview(url.value, next)
        next
    }

    private companion object {
        const val CHATS_READ = 12
        const val CHATS_PER_BOT = 4
        const val LINES_PER_CHAT = 12
        const val LINE_CHARS = 300
    }
}
