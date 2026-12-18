package dev.hermeskotlin.core.agents4

import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.CheckpointDiff
import dev.hermeskotlin.core.chat.boolean
import dev.hermeskotlin.core.chat.int
import dev.hermeskotlin.core.chat.string
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Everything the agent changed in the chat's working folder this session (`rollback.session_diff`): the folder now
 * against the session's earliest checkpoint. [diff] is cut to fit one frame; [diffLines] counts the whole of it.
 */
data class SessionChanges(
    /** False when the session's checkpoint policy takes none, so there's nothing to compare against. */
    val enabled: Boolean = true,
    val diff: CheckpointDiff = CheckpointDiff(),
    val diffLines: Int = 0,
    /** No checkpoint yet, or nothing differs since the first. */
    val empty: Boolean = false,
    /** The gateway has no `rollback.session_diff` (older than the classic CLI's `/diff session`). */
    val unsupported: Boolean = false,
) {
    /** The diff came back shorter than it is. */
    val cut: Boolean get() = diffLines > 0 && diff.diff.lines().size < diffLines

    companion object {
        fun parse(result: JsonObject?): SessionChanges {
            val enabled = result.boolean("enabled") ?: true
            if (!enabled) return SessionChanges(enabled = false)
            if (result.boolean("success") == false) {
                return SessionChanges(diff = CheckpointDiff(error = result.string("error")?.takeIf { it.isNotBlank() } ?: "Couldn't read the changes."))
            }
            val diff = CheckpointDiff(stat = result.string("stat").orEmpty(), diff = result.string("diff").orEmpty())
            return SessionChanges(diff = diff, diffLines = result.int("diff_lines") ?: 0, empty = result.boolean("empty") == true || diff.unchanged)
        }
    }
}

/**
 * The best known test or check evidence for the session's work (`verification.status`): read-only, it never runs a
 * check. [status] is `disabled`, `not_applicable`, `unverified`, `stale`, `unknown`, or the latest check's own status
 * (`passed`, `failed`, …).
 */
data class SessionVerification(
    val status: String,
    val command: String? = null,
    val kind: String? = null,
    val scope: String? = null,
    val exitCode: Int? = null,
    val at: String? = null,
    val summary: String? = null,
    val changedPaths: List<String> = emptyList(),
) {
    /** Worth a line on the sheet: a check that ran, or work that changed files and was never checked. */
    val worthShowing: Boolean get() = status !in setOf("disabled", "not_applicable", "unknown", "")

    val passed: Boolean get() = status in setOf("passed", "pass", "ok", "success", "succeeded")
    val failed: Boolean get() = status in setOf("failed", "fail", "error", "errored")

    companion object {
        fun parse(result: JsonObject?): SessionVerification? {
            val info = result?.get("verification") as? JsonObject ?: return null
            val evidence = info["evidence"] as? JsonObject
            return SessionVerification(
                status = info.string("status").orEmpty().lowercase(),
                command = evidence.string("command")?.takeIf { it.isNotBlank() } ?: evidence.string("canonical_command"),
                kind = evidence.string("kind"),
                scope = evidence.string("scope"),
                exitCode = evidence.int("exit_code"),
                at = evidence.string("created_at"),
                summary = evidence.string("output_summary")?.takeIf { it.isNotBlank() },
                changedPaths = (info["changed_paths"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            )
        }
    }
}

/** The whole session's changes, or why they couldn't be read. */
suspend fun ChatSession.sessionChanges(): SessionChanges {
    val client = connectedClient() ?: return SessionChanges(diff = CheckpointDiff(error = SESSION_CHANGES_NOT_CONNECTED))
    return try {
        val runtimeId = liveIdForCheckpoints(client) ?: return SessionChanges(diff = CheckpointDiff(error = SESSION_CHANGES_NOT_CONNECTED))
        SessionChanges.parse(client.request("rollback.session_diff", buildJsonObject { put("session_id", runtimeId) }) as? JsonObject)
    } catch (e: CancellationException) {
        throw e
    } catch (e: RpcException) {
        if (e.code == METHOD_NOT_FOUND) SessionChanges(unsupported = true) else SessionChanges(diff = CheckpointDiff(error = e.message))
    } catch (e: Exception) {
        SessionChanges(diff = CheckpointDiff(error = e.message ?: "Couldn't read the changes."))
    }
}

/** The session's verification evidence, or null when the gateway doesn't answer `verification.status`. */
suspend fun ChatSession.sessionVerification(): SessionVerification? {
    val client = connectedClient() ?: return null
    val ids = state.value.let { listOfNotNull(it.storedSessionId, it.runtimeSessionId) }
    val id = ids.firstOrNull() ?: return null
    return try {
        SessionVerification.parse(
            client.request(
                "verification.status",
                buildJsonObject {
                    put("session_id", id)
                    profile?.takeIf { client.sessionAuthority }?.let { put("profile", it) }
                },
            ) as? JsonObject,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A gateway without the method, or one that couldn't answer: the sheet shows no verification line.
        null
    }
}

private const val METHOD_NOT_FOUND = -32601
internal const val SESSION_CHANGES_NOT_CONNECTED = "Not connected to the gateway."
