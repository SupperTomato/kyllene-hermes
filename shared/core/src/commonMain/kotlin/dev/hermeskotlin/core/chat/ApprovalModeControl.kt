package dev.hermeskotlin.core.chat

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Hermes's approval mode (`approvals.mode`): [Manual] asks before every risky command, [Smart] lets an auxiliary model
 * wave through the low-risk ones, [Off] runs them without asking. One setting for the profile, read and written over
 * `config.get` / `config.set` as Hermes Desktop's approval-mode menu does.
 */
enum class ApprovalMode(val wire: String) {
    Manual("manual"),
    Smart("smart"),
    Off("off"),
    ;

    companion object {
        /** A value the gateway reported; anything unknown is read as [Manual], the safe one. */
        fun fromWire(value: String?): ApprovalMode = entries.firstOrNull { it.wire == value?.trim()?.lowercase() } ?: Manual
    }
}

/** The profile's approval mode (`config.get approvals.mode`); null while not connected or when the gateway can't say. */
suspend fun ChatSession.readApprovalMode(): ApprovalMode? {
    val client = transcript2Client() ?: return null
    return try {
        val result = client.request("config.get", buildJsonObject { put("key", APPROVAL_MODE_KEY) }) as? JsonObject
        result.string("value")?.let(ApprovalMode::fromWire)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/** Sets the profile's approval mode to [mode] (`config.set approvals.mode`); what the gateway settled on, or null on failure. */
suspend fun ChatSession.writeApprovalMode(mode: ApprovalMode): ApprovalMode? {
    val client = transcript2Client() ?: return null
    return try {
        val result = client.request(
            "config.set",
            buildJsonObject {
                put("key", APPROVAL_MODE_KEY)
                put("value", mode.wire)
            },
        ) as? JsonObject
        ApprovalMode.fromWire(result.string("value") ?: mode.wire)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

private const val APPROVAL_MODE_KEY = "approvals.mode"
