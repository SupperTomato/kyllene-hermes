package dev.hermeskotlin.core.cron

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.chat.string
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * Which scheduled jobs a chat made, for the chip in its header (ported from Iris's `chatJobs.ts`).
 *
 * Iris matches a job to its chat by the gateway's `origin.chat_id`. Hermes stamps that only on jobs made from a
 * messaging platform (`cron/job_args.py` `_origin_from_env`): a job the agent makes in one of Luna's chats has no
 * origin and no other link to the chat. So a chat's jobs are, first, the ones its own `cronjob_manage` calls
 * created (the tool's reply names the new job's id), remembered on this device by [Ops4ChatJobLinks] so they
 * outlive the transcript's older pages, and then any job whose origin names the chat.
 */
object Ops4ChatJobs {
    /** The scheduled-jobs tool, by its current and its older name. */
    val TOOLS = setOf("cronjob_manage", "cronjob")

    /** An ended job stays on the chip this long after its last run (Iris's `ENDED_JOB_SHOWN_MS`). */
    const val ENDED_SHOWN_SECONDS = 6 * 3_600.0

    /** A run claim older than this is taken as a stale claim, not a run in progress. */
    const val RUNNING_AT_MOST_SECONDS = 2 * 3_600.0

    private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }
    private val JOB_ID = Regex(""""job_id"\s*:\s*"([^"\\]{1,200})"""")
    private val REMOVED = Regex(""""removed_job"\s*:\s*\{\s*"id"\s*:\s*"([^"\\]{1,200})"""")

    /** The ids a finished tool call created and removed; empty for any other tool, a failed call or an odd reply. */
    fun fromTool(tool: ToolActivity): Pair<Set<String>, Set<String>> {
        if (tool.name !in TOOLS || tool.running || tool.failed) return emptySet<String>() to emptySet()
        val output = tool.output ?: return emptySet<String>() to emptySet()
        val reply = runCatching { lenient.parseToJsonElement(output) as? JsonObject }.getOrNull()
        if (reply != null) {
            if ((reply["success"] as? JsonPrimitive)?.booleanOrNull == false) return emptySet<String>() to emptySet()
            val created = setOfNotNull(reply.string("job_id")?.takeIf { it.isNotBlank() })
            val removed = setOfNotNull((reply["removed_job"] as? JsonObject).string("id")?.takeIf { it.isNotBlank() })
            return created to removed
        }
        // A reply cut short or wrapped in text: its ids are still plain to read.
        return JOB_ID.findAll(output).map { it.groupValues[1] }.toSet() to REMOVED.findAll(output).map { it.groupValues[1] }.toSet()
    }

    /** The ids the chat's own tool calls made, minus those they removed since, in the order made. */
    fun fromMessages(messages: List<ChatMessage>): Pair<List<String>, Set<String>> {
        val created = LinkedHashSet<String>()
        val removed = HashSet<String>()
        for (message in messages) {
            if (message !is ChatMessage.Assistant) continue
            for (tool in message.tools) {
                val (made, gone) = fromTool(tool)
                created += made
                removed += gone
            }
        }
        return created.toList() to removed
    }

    /** The jobs of a chat known by [chatIds] (its stored and runtime ids): those in [linked] or naming it as origin. */
    fun jobsFor(jobs: List<CronJob>, linked: Collection<String>, chatIds: Set<String>): List<CronJob> {
        val ids = linked.toSet()
        return jobs.filter { it.id in ids || it.originChatId?.let { origin -> origin in chatIds } == true }
    }

    /** What the chip says, for the jobs [jobsFor] found, at [now] (epoch seconds); null hides it. */
    fun chip(jobs: List<CronJob>, now: Double): Ops4JobsChip? {
        val shown = jobs.filter { job -> job.ops4Shown(now) }
        if (shown.isEmpty()) return null
        val running = shown.filter { it.ops4Running(now) }
        val failed = shown.filter { it.problem != null }
        val next = shown.mapNotNull { it.nextRunEpochSeconds }.filter { it >= now - 60 }.minOrNull()
        val kind = when {
            running.isNotEmpty() -> Ops4JobsChipKind.Running
            failed.isNotEmpty() -> Ops4JobsChipKind.Failed
            next != null -> Ops4JobsChipKind.Scheduled
            else -> Ops4JobsChipKind.Ended
        }
        return Ops4JobsChip(kind, shown, nextRunEpochSeconds = next)
    }
}

enum class Ops4JobsChipKind { Running, Failed, Scheduled, Ended }

data class Ops4JobsChip(val kind: Ops4JobsChipKind, val jobs: List<CronJob>, val nextRunEpochSeconds: Double?)

/** The chat the gateway says made the job, on jobs made from a messaging platform. */
val CronJob.originChatId: String? get() = (origin as? JsonObject).string("chat_id")?.takeIf { it.isNotBlank() }

/** A run claimed and not yet ended, within [Ops4ChatJobs.RUNNING_AT_MOST_SECONDS]. */
fun CronJob.ops4Running(now: Double): Boolean {
    val at = (runClaim as? JsonObject).string("at").epochSeconds() ?: return false
    return now - at in 0.0..Ops4ChatJobs.RUNNING_AT_MOST_SECONDS
}

/** On the chip: scheduled, running or failed; a finished or paused one only for a while after its last run. */
fun CronJob.ops4Shown(now: Double): Boolean {
    if (ops4Running(now) || problem != null && !paused) return true
    if (!paused && state != "completed" && nextRunEpochSeconds != null) return true
    val last = lastRunEpochSeconds ?: return false
    return now - last <= Ops4ChatJobs.ENDED_SHOWN_SECONDS
}

/**
 * The jobs this device saw each chat make, by chat id, so the chip finds them when the tool call that made them is
 * no longer in the loaded transcript. Kept for the last [MAX_CHATS] chats; no job text, only ids.
 */
class Ops4ChatJobLinks(private val store: KeyValueStore) {
    private val lock = Mutex()
    private var cache: MutableMap<String, List<String>>? = null

    suspend fun jobsOf(chatId: String): List<String> = lock.withLock { load()[chatId].orEmpty() }

    /** Adds [created] to [chatId]'s jobs and drops [removed]; writes only on a change. */
    suspend fun record(chatId: String, created: Collection<String>, removed: Collection<String> = emptyList()): List<String> = lock.withLock {
        val all = load()
        val before = all[chatId].orEmpty()
        val after = (before + created.filter { it !in before }).filter { it !in removed }.takeLast(MAX_JOBS_PER_CHAT)
        if (after == before) return@withLock before
        all.remove(chatId)
        if (after.isNotEmpty()) all[chatId] = after
        while (all.size > MAX_CHATS) all.remove(all.keys.first())
        store.put(KEY, Json.encodeToString(all.toMap()))
        after
    }

    private suspend fun load(): MutableMap<String, List<String>> = cache ?: run {
        val read = store.get(KEY)?.let { runCatching { Json.decodeFromString<Map<String, List<String>>>(it) }.getOrNull() }.orEmpty()
        LinkedHashMap(read).also { cache = it }
    }

    companion object {
        const val KEY = "ops4.chat_jobs.v1"
        const val MAX_CHATS = 300
        const val MAX_JOBS_PER_CHAT = 50
    }
}
