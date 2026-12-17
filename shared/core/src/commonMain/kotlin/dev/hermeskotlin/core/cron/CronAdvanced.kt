package dev.hermeskotlin.core.cron

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** How a scheduled job checks for a change before it runs its agent. */
enum class CronMonitorMode { None, Script, Url }

/**
 * A scheduled job's advanced fields, as the job editor holds them (ported from Conduit's `CronJobDraft`):
 *
 * - [script]: a pre-run script in the profile's scripts folder. Its output joins the prompt, or, when the job
 *   doesn't [runsAgent], is the whole message (`no_agent`), and an empty output sends nothing.
 * - [skills]: the skills loaded before the prompt runs.
 * - [continuity]: each run sees the job's own previous output (`context_from`'s `self`); [otherContext] are
 *   other jobs whose latest output joins, kept as they are since the form doesn't show them.
 * - a change monitor ([monitorMode]): a script or a URL checked first each tick; while its output is
 *   unchanged the agent doesn't run. Not for a script-only job, which the gateway refuses.
 *
 * Create (`POST /api/cron/jobs`) takes the script, `no_agent`, skills and `context_from`, but not the monitor:
 * that follows as one edit once the job exists ([followUp]). An edit sends only what changed ([changes]).
 */
data class CronAdvanced(
    val script: String = "",
    val runsAgent: Boolean = true,
    val skills: List<String> = emptyList(),
    val continuity: Boolean = false,
    val otherContext: List<String> = emptyList(),
    val monitorMode: CronMonitorMode = CronMonitorMode.None,
    val monitorScript: String = "",
    val monitorUrl: String = "",
) {
    /** What Hermes stores in `context_from`: the other jobs, then `self` for [continuity]. */
    val savedContextFrom: List<String> get() = if (continuity) otherContext + SELF else otherContext

    /** The monitor as Hermes stores it, `(monitor_script, monitor_url)`: one source, both empty when off or script-only. */
    val savedMonitor: Pair<String, String>
        get() = if (!runsAgent) {
            "" to ""
        } else {
            when (monitorMode) {
                CronMonitorMode.None -> "" to ""
                CronMonitorMode.Script -> monitorScript.trim() to ""
                CronMonitorMode.Url -> "" to monitorUrl.trim()
            }
        }

    /** Whether any of these fields is set: an editor opens its Advanced section when one is. */
    val inUse: Boolean
        get() = script.isNotBlank() || !runsAgent || skills.isNotEmpty() || continuity || savedMonitor != ("" to "")

    /** Why the job can't be saved with [prompt], or null. */
    fun problem(prompt: String): CronAdvancedProblem? = when {
        !runsAgent && script.isBlank() -> CronAdvancedProblem.ScriptOnlyNeedsScript
        runsAgent && prompt.isBlank() && script.isBlank() && skills.isEmpty() -> CronAdvancedProblem.NeedsPrompt
        runsAgent && monitorMode == CronMonitorMode.Script && monitorScript.isBlank() -> CronAdvancedProblem.MonitorNeedsScript
        runsAgent && monitorMode == CronMonitorMode.Url && !isWebAddress(monitorUrl.trim()) -> CronAdvancedProblem.MonitorNeedsUrl
        else -> null
    }

    /** The prompt to save: a script-only job runs no agent, so it keeps none. */
    fun promptToSave(prompt: String): String = if (runsAgent) prompt else ""

    /**
     * Where a job delivers once it's script-only: such a run writes no session for the Inbox to file, so
     * `inbox` goes (Hermes' own default, `local`, if nothing is left); the other targets stay.
     */
    fun deliverToSave(deliver: String): String {
        if (runsAgent) return deliver
        val parts = deliver.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.none { it.equals(INBOX, ignoreCase = true) }) return deliver
        return parts.filterNot { it.equals(INBOX, ignoreCase = true) }.joinToString(",").ifEmpty { "local" }
    }

    /** [draft] with what create takes of these fields. */
    fun applyTo(draft: CronJobDraft): CronJobDraft = draft.copy(
        prompt = promptToSave(draft.prompt),
        deliver = deliverToSave(draft.deliver),
        script = script.trim().ifEmpty { null },
        noAgent = if (runsAgent) null else true,
        skills = skills.ifEmpty { null },
        contextFrom = savedContextFrom.ifEmpty { null },
    )

    /** What create can't take: the monitor, saved as one edit after the job exists; null when there's none. */
    fun followUp(): Map<String, JsonElement>? {
        val (script, url) = savedMonitor
        return buildMap {
            if (script.isNotEmpty()) put(MONITOR_SCRIPT, JsonPrimitive(script))
            if (url.isNotEmpty()) put(MONITOR_URL, JsonPrimitive(url))
        }.ifEmpty { null }
    }

    /** An edit's `updates` for these fields: only those that differ from [original]. Empty clears. */
    fun changes(original: CronAdvanced): Map<String, JsonElement> = buildMap {
        if (script.trim() != original.script.trim()) put("script", JsonPrimitive(script.trim()))
        if (runsAgent != original.runsAgent) put("no_agent", JsonPrimitive(!runsAgent))
        if (skills != original.skills) put("skills", JsonArray(skills.map(::JsonPrimitive)))
        if (savedContextFrom != original.savedContextFrom) put("context_from", JsonArray(savedContextFrom.map(::JsonPrimitive)))
        // Both together: the gateway refuses a job with two sources, so switching from one to the other clears it.
        if (savedMonitor != original.savedMonitor) {
            put(MONITOR_SCRIPT, JsonPrimitive(savedMonitor.first))
            put(MONITOR_URL, JsonPrimitive(savedMonitor.second))
        }
    }

    companion object {
        const val SELF = "self"
        const val INBOX = "inbox"
        private const val MONITOR_SCRIPT = "monitor_script"
        private const val MONITOR_URL = "monitor_url"

        /** The fields as [job] has them. */
        fun of(job: CronJob): CronAdvanced {
            val refs = job.contextFromRefs
            val monitorScript = job.monitorScript?.trim().orEmpty()
            val monitorUrl = job.monitorUrl?.trim().orEmpty()
            val runsAgent = job.noAgent != true
            return CronAdvanced(
                script = job.script?.trim().orEmpty(),
                runsAgent = runsAgent,
                skills = job.attachedSkills,
                continuity = refs.any { it.equals(SELF, ignoreCase = true) },
                otherContext = refs.filterNot { it.equals(SELF, ignoreCase = true) },
                monitorMode = when {
                    runsAgent && monitorScript.isNotEmpty() -> CronMonitorMode.Script
                    runsAgent && monitorUrl.isNotEmpty() -> CronMonitorMode.Url
                    else -> CronMonitorMode.None
                },
                monitorScript = monitorScript,
                monitorUrl = monitorUrl,
            )
        }

        /** Skills typed as a list: split at commas and line breaks, blanks and repeats left out. */
        fun parseSkills(text: String): List<String> =
            text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        private fun isWebAddress(value: String): Boolean =
            (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) &&
                value.substringAfter("://").isNotBlank() && value.none { it.isWhitespace() }
    }
}

/** Why the advanced fields stop a save. */
enum class CronAdvancedProblem {
    /** A script-only job has nothing to run without its script. */
    ScriptOnlyNeedsScript,

    /** An agent job needs a prompt, a script or a skill. */
    NeedsPrompt,
    MonitorNeedsScript,
    MonitorNeedsUrl,
}

/** A loose list field (a list, one string, or a comma-separated string) as its non-blank entries. */
internal fun JsonElement?.looseStrings(): List<String> = when (this) {
    is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
    is JsonPrimitive -> contentOrNull?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    else -> emptyList()
}

/** The job's skills in Hermes' order, with the legacy single `skill`, without blanks or repeats. */
val CronJob.attachedSkills: List<String>
    get() = (skillList.looseStrings().ifEmpty { listOfNotNull(skill?.trim()?.takeIf { it.isNotEmpty() }) }).distinct()

/** The job's `context_from` references (`self` or other jobs' ids). */
val CronJob.contextFromRefs: List<String> get() = contextFrom.looseStrings()
