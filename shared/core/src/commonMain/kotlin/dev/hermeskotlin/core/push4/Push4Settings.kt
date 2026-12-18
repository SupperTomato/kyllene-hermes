package dev.hermeskotlin.core.push4

import kotlinx.serialization.Serializable

/**
 * Push and approvals (push4, round 4): one value at the end of `AppSettings` (`push4`), this device's only. Pairing
 * with the official connector, approvals from scripts and terminal sessions, and answering from a push off-network
 * are all off until the user turns them on.
 */
@Serializable
data class Push4Settings(
    /**
     * Luna is paired with the official connector's push and hears it through its relay (R3-0-10): the app listens on
     * its push channel (the ntfy topic or the UnifiedPush distributor Notifications anywhere uses) for it.
     */
    val connectorPush: Boolean = false,
    /** Profiles that may not notify, push or ring this phone, per gateway URL; none listed: every profile may ([156]). */
    val blockedProfiles: Map<String, List<String>> = emptyMap(),
    /** Every push accepted is kept on this phone, to read in full from the Inbox ([158]); capped in size and age. */
    val pushLog: Boolean = true,
    /** Approve and Deny on a push or log entry carrying a `[proposal:N]` marker, sending `/proposal yes|no N` ([158]). */
    val proposalButtons: Boolean = true,
    /** Scripts on the gateway's computer may ask this phone's permission before they act (A16, luna-approvals). */
    val scriptApprovals: Boolean = false,
    /** Approvals of terminal (CLI) Hermes sessions come to this phone (R3-32-8, luna-approvals). */
    val cliApprovals: Boolean = false,
    /**
     * An approval push can be answered while the gateway can't be reached, through the push channel back
     * (herald-push's reply topic, end-to-end encrypted, `p2g`) ([178]).
     */
    val offlineAnswers: Boolean = false,
) {
    /** Whether [profile] of [gateway] may notify, push or ring this phone; a call without a profile always may. */
    fun allows(gateway: String?, profile: String?): Boolean =
        profile == null || gateway == null || profile !in blockedProfiles[gateway].orEmpty()

    /** [profile] of [gateway] allowed or not. */
    fun withProfile(gateway: String, profile: String, allowed: Boolean): Push4Settings {
        val now = blockedProfiles[gateway].orEmpty().toSet()
        val next = if (allowed) now - profile else now + profile
        return copy(blockedProfiles = if (next.isEmpty()) blockedProfiles - gateway else blockedProfiles + (gateway to next.sorted()))
    }
}
