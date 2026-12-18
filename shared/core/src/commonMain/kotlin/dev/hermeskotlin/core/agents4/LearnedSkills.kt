package dev.hermeskotlin.core.agents4

import dev.hermeskotlin.core.admin.AdminRest
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** What the `luna-skill-learning` plugin can do here (`GET /health`). */
@Serializable
data class SkillLearningHealth(val status: String = "", val version: Int = 0, val ledger: Boolean = false)

/** A skill Hermes made or improved lately, from the skill usage ledger (skills/.usage.json). */
@Serializable
data class LearnedSkill(
    val name: String,
    /** `agent` (it wrote the skill itself), `learn` (taught with /learn), or null. */
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("patch_count") val patchCount: Int = 0,
    @SerialName("last_patched_at") val lastPatchedAt: String? = null,
    @SerialName("use_count") val useCount: Int = 0,
    @SerialName("last_used_at") val lastUsedAt: String? = null,
    val state: String = "active",
    /** Made within the window (else it was only improved in it). */
    val new: Boolean = false,
)

/** One change to a skill from the audit ledger (skills/.curator_ledger.jsonl), with its SKILL.md diff. */
@Serializable
data class LearnedSkillChange(
    val id: String? = null,
    val ts: String? = null,
    /** `agent`, `curator` or `user`. */
    val actor: String? = null,
    /** `create`, `patch`, `edit`, `write_file`, `archive`, `delete`, `rollback`… */
    val action: String? = null,
    val skill: String? = null,
    val diff: String = "",
    val truncated: Boolean = false,
)

@Serializable
data class LearnedSkillsWire(
    val since: String? = null,
    val skills: List<LearnedSkill> = emptyList(),
    val changes: List<LearnedSkillChange> = emptyList(),
    val ledger: Boolean = true,
)

/**
 * The week's learning, for the Learning page. [fromPlugin] false means it came from the learning graph alone (a gateway
 * without `luna-skill-learning`): then a skill's last activity stands in for when it was made or improved, nothing
 * says which, and there are no diffs.
 */
data class LearnedSkills(
    val created: List<LearnedSkill>,
    val improved: List<LearnedSkill>,
    val changes: List<LearnedSkillChange>,
    val fromPlugin: Boolean,
    /** The plugin is there but the gateway's skill ledger is switched off (skills.ledger), so no diffs. */
    val ledgerOff: Boolean = false,
) {
    /** "Hermes learned N skills this week". */
    val count: Int get() = created.size + improved.size

    /** The changes to [skill], newest first. */
    fun changesOf(skill: String): List<LearnedSkillChange> = changes.filter { it.skill == skill }
}

/**
 * Skills Hermes created or improved this week. With the `luna-skill-learning` gateway plugin (server-patches/
 * port4-agents4) it reads the usage ledger's created/patched fields and each change's SKILL.md diff; without it, the
 * learning graph's agent-made skills that were active in the window, and the page says what's missing. After
 * hermes-studio's Learning panel (MIT).
 */
class LearnedSkillsApi(client: HttpClient) : AdminRest(client) {

    suspend fun health(url: GatewayUrl): ApiResult<SkillLearningHealth> = getJson(url, path("health"), null)

    suspend fun week(url: GatewayUrl, profile: String?, days: Int = 7, nowEpochSeconds: Long): ApiResult<LearnedSkills> {
        val plugin = health(url)
        if (plugin is ApiResult.Success && plugin.value.status == "ok") {
            return getJson<LearnedSkillsWire>(url, path("recent"), profile) { parameter("days", days) }.map { wire ->
                LearnedSkills(
                    created = wire.skills.filter { it.new },
                    improved = wire.skills.filter { !it.new },
                    changes = wire.changes,
                    fromPlugin = true,
                    ledgerOff = !wire.ledger,
                )
            }
        }
        // No plugin (404) or an odd answer: the stock learning graph, without what only the ledger knows.
        return getJson<LearnedGraphWire>(url, "api/learning/graph", profile).map { graph -> learnedFromGraph(graph, nowEpochSeconds - days * 86_400L) }
    }

    companion object {
        const val PLUGIN = "luna-skill-learning"
        private fun path(route: String) = "api/plugins/$PLUGIN/$route"
    }
}

@Serializable
data class LearnedGraphNode(
    val id: String = "",
    val label: String = "",
    val kind: String = "skill",
    val timestamp: Long? = null,
    val useCount: Int = 0,
    val state: String? = null,
    val createdBy: String? = null,
)

@Serializable
data class LearnedGraphWire(val nodes: List<LearnedGraphNode> = emptyList())

/**
 * The learning graph's skills Hermes made itself (or was taught with /learn) that were active since [since] (epoch
 * seconds): the graph's timestamp is a skill's newest activity, so made, improved and used can't be told apart.
 */
fun learnedFromGraph(graph: LearnedGraphWire, since: Long): LearnedSkills {
    val learned = graph.nodes
        .filter { it.kind == "skill" && it.createdBy in setOf("agent", "learn") && it.state != "archived" && (it.timestamp ?: 0) >= since }
        .sortedByDescending { it.timestamp ?: 0 }
        .map { LearnedSkill(name = it.label.ifBlank { it.id }, createdBy = it.createdBy, useCount = it.useCount, state = it.state ?: "active") }
    return LearnedSkills(created = emptyList(), improved = learned, changes = emptyList(), fromPlugin = false)
}

/** An ISO time from the ledgers as epoch seconds; null when it doesn't parse (naive times are UTC there). */
@OptIn(ExperimentalTime::class)
fun learnedEpochSeconds(iso: String?): Long? {
    val raw = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val withZone = if (Regex("""(Z|[+-]\d\d:?\d\d)$""").containsMatchIn(raw)) raw else "${raw}Z"
    return runCatching { Instant.parse(withZone).epochSeconds }.getOrNull()
}
