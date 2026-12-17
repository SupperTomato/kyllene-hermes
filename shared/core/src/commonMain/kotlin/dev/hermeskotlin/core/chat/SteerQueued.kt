package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Steering a prompt that waits in the queue: `prompt.steer_queued` (gateway/session_queued_controls.py) hands the
 * queued admission's text to the running turn, which reads it after its current step instead of waiting for the turn
 * to end. Only the session authority has it, and only for the rows whose `pending` entry lists `steer` in `controls`
 * (plain text from an interactive client); an older owner lists none, so there nothing offers it.
 */

/** The queued admissions a session authority `pending` list offers `steer` for; null when [pending] isn't such a list. */
internal fun steerableAdmissions(pending: JsonElement?): Set<String>? {
    val rows = pending as? JsonArray ?: return null
    return rows.mapNotNullTo(mutableSetOf()) { row ->
        val admission = row as? JsonObject ?: return@mapNotNullTo null
        val controls = admission["controls"] as? JsonArray ?: return@mapNotNullTo null
        val steer = controls.any { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull == STEER_CONTROL }
        admission.string("admission_id")?.takeIf { it.isNotBlank() && steer && admission.string("status") == "queued" }
    }
}

/** Whether queued prompt [key] can be steered into the running turn now: the session authority offers `steer` for it. */
fun ChatState.canSteerQueued(key: String): Boolean {
    if (!running) return false
    val prompt = messages.firstOrNull { it.key == key } as? ChatMessage.User ?: return false
    val admission = prompt.admissionId ?: return false
    return prompt.queued && !prompt.pending && prompt.check == null && admission in steerableAdmissions
}

/** Why `prompt.steer_queued` was turned down, in a line for the user, by the refusal's reason. */
internal fun steerQueuedRefusal(reason: String?, methodMissing: Boolean): String = when {
    methodMissing || reason == "unsupported_control" -> "This gateway can’t steer a queued message, so it stays in the queue."
    reason == "admission_started" -> "Its turn already started, so it wasn’t steered."
    reason == "session_idle" -> "Nothing is running to steer it into; it runs next."
    reason == "steer_unavailable" -> "The running reply can’t take a steer right now, so it stays in the queue."
    else -> "Couldn’t steer the queued message. It’s still waiting."
}

/** The queued-row verb `prompt.steer_queued` serves (`CanonicalPendingAdmission.controls`). */
private const val STEER_CONTROL = "steer"
