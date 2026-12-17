package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** How long an Allow lasts for a tool: this once, 10 minutes, an hour, or until the user revokes it. */
enum class PhoneApprovalSpan(val millis: Long) {
    Once(0),
    TenMinutes(10 * 60_000L),
    Hour(60 * 60_000L),
    UntilRevoked(Long.MAX_VALUE),
}

/** [tool] (a `PhoneTool.id`) runs without asking until [untilMillis]; [Long.MAX_VALUE] until it's revoked. */
@Serializable
data class PhoneApprovalGrant(val tool: String, val untilMillis: Long)

/**
 * Approvals given for a while: after Allow for 10 minutes, an hour or until revoked, the tool's changes run without a
 * question each time, so a run of calls in a voice session doesn't prompt every time. Destructive actions (moving an
 * existing event, recording, the camera) still always ask: the tools say which ([alwaysAsks]). Grants are listed on the
 * Phone tools page and can be revoked one by one or all at once; turning a tool off revokes its grant.
 */
class PhoneApprovalGrants(store: KeyValueStore, scope: CoroutineScope, private val now: () -> Long = ::getTimeMillis) :
    PhoneAccessKept<List<PhoneApprovalGrant>>(store, scope, "phone.access.approvals.v1", ListSerializer(PhoneApprovalGrant.serializer()), emptyList()) {

    /** Whether [tool]'s next change may run without asking. */
    fun allows(tool: PhoneTool): Boolean = !alwaysAsks(tool) && value.value.any { it.tool == tool.id && it.untilMillis > now() }

    /** The grants still running, soonest to end first. */
    fun active(): List<PhoneApprovalGrant> = value.value.filter { it.untilMillis > now() }.sortedBy { it.untilMillis }

    fun grant(tool: PhoneTool, span: PhoneApprovalSpan) {
        if (span == PhoneApprovalSpan.Once || alwaysAsks(tool)) return
        val until = if (span == PhoneApprovalSpan.UntilRevoked) Long.MAX_VALUE else now() + span.millis
        val at = now()
        update { list -> list.filter { it.tool != tool.id && it.untilMillis > at } + PhoneApprovalGrant(tool.id, until) }
    }

    fun revoke(tool: String) {
        update { list -> list.filter { it.tool != tool } }
    }

    fun revokeAll() {
        update { emptyList() }
    }

    /** Drops the grants of tools no longer switched on, so turning a tool off and on again asks again. */
    fun keepOnly(enabled: Set<PhoneTool>) {
        val ids = enabled.map { it.id }.toSet()
        if (value.value.any { it.tool !in ids }) update { list -> list.filter { it.tool in ids } }
    }

    companion object {
        /** Tools whose every use asks, whatever was allowed before: they record the user or their surroundings. */
        fun alwaysAsks(tool: PhoneTool): Boolean = tool == PhoneTool.Camera || tool == PhoneTool.Record ||
            dev.hermeskotlin.core.phone.tools3.PhoneTools3.alwaysAsks(tool)
    }
}
