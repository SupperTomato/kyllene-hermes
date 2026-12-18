package dev.hermeskotlin.core.botscreen

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/*
 * A bot's screen: the gateway's Bot Desktop (a virtual X display with Xfce on a Linux gateway host, `display.*` in
 * tui_gateway/methods_display.py), watched live and taken over by the user. Not the in-chat agent screens (A2UI).
 * Ported from Giton22/kyllene PR #319 (MIT).
 */

/**
 * Who is driving a bot's screen: the agent, or a human watching it. The holder's viewer id is a capability and never
 * leaves the gateway; [viewerHash] is the part a client may see, so a client can recognise itself as the holder.
 */
data class DisplayLease(
    val holder: String,
    val viewerHash: String? = null,
    val since: Double = 0.0,
    val epoch: Long = 0,
    val reason: String = "",
) {
    val heldByHuman: Boolean get() = holder == HUMAN

    companion object {
        const val AGENT = "agent"
        const val HUMAN = "human"
    }
}

/**
 * The gateway's snapshot of one profile's screen: whether the host can run one, whether it runs now, and who holds
 * it. A field the gateway left out is absent here rather than guessed.
 */
data class DisplayStatus(
    val profile: String = "",
    /** The host can run a screen at all (a Linux gateway host). */
    val supported: Boolean = false,
    val installed: Boolean = false,
    /** The programs the host lacks, when it isn't installed. */
    val missing: List<String> = emptyList(),
    val running: Boolean = false,
    val display: String? = null,
    val geometry: String = "",
    /** The exact line to run on the gateway host to install what's missing. */
    val installCommand: String? = null,
    /** Why the screen can't start now (memory, say); null when it may. */
    val blocker: String? = null,
    /** Where the screen runs: `gateway`, or `terminal:<backend>` inside the terminal's sandbox. */
    val placement: String = "gateway",
    val lease: DisplayLease = DisplayLease(DisplayLease.AGENT),
    /** The gateway's key for the profile (its home), which its `display.*` events name. */
    val profileKey: String = "",
) {
    /** The screen runs inside the terminal backend's sandbox rather than on the gateway host. */
    val inSandbox: Boolean get() = placement.startsWith("terminal")
}

/** A ticket for the display stream, with the viewer id the gateway minted alongside it. */
data class DisplayTicket(
    val ticket: String,
    val path: String,
    val viewerId: String,
    val status: DisplayStatus,
)

internal fun JsonObject.toDisplayLease(): DisplayLease = DisplayLease(
    holder = string("holder") ?: DisplayLease.AGENT,
    viewerHash = string("viewer_hash"),
    since = double("since") ?: 0.0,
    epoch = long("epoch") ?: 0,
    reason = string("reason").orEmpty(),
)

internal fun JsonObject.toDisplayStatus(profile: String): DisplayStatus = DisplayStatus(
    profile = string("profile") ?: profile,
    supported = bool("supported") ?: false,
    installed = bool("installed") ?: false,
    missing = strings("missing"),
    running = bool("running") ?: false,
    display = string("display"),
    geometry = string("geometry").orEmpty(),
    installCommand = string("install_command"),
    blocker = string("blocker"),
    placement = string("placement") ?: "gateway",
    lease = (this["lease"] as? JsonObject)?.toDisplayLease() ?: DisplayLease(DisplayLease.AGENT),
    profileKey = string("profile_key").orEmpty(),
)

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

@Suppress("unused")
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.strings(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }.orEmpty()
