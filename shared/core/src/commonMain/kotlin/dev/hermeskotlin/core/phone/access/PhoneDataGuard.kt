package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ToolActivity

/**
 * The phone-data guard: once a chat's agent has read private data from the phone (contacts, calendar, health, location,
 * screen time, notifications), a link, a link card or a screen's button in that chat opens only after the user saw its
 * full address and said yes, so text injected into what was read can't send the data away in a URL. Worked out from the
 * chat's own tool calls, so it holds after the chat is reloaded.
 */
object PhoneDataGuard {
    /** Tools that put phone data in the agent's context: herald-push's `phone_*` and the connector's `mobile_*`. */
    val READS: Set<String> = setOf(
        "phone_contacts", "phone_calendar", "phone_health", "phone_location", "phone_screen_time", "phone_sensors",
        "phone_geofence", "phone_notifications", "phone_sms", "phone_call_log", "phone_photos", "phone_wifi",
        "phone_messages", "phone_watch", "phone_otp_reveal",
        // Screen control reads whatever the screen shows (phonecontrol4).
        "phone_control",
        "phone_theft_location", "phone_theft_response",
        "mobile_devices", "mobile_request_result", "mobile_calendar_events", "mobile_reminders_list", "mobile_health_summary",
        "mobile_location", "mobile_contacts_search", "mobile_alarms_list",
    )

    /** Tools that call another tool by name (MCP bridges, delegation): they count when what they were given names one. */
    private val WRAPPERS = setOf("tool_call", "call_tool", "mcp_call", "delegate_task", "execute_code")

    fun readsPhoneData(tool: ToolActivity): Boolean {
        if (tool.name in READS) return true
        if (tool.name in WRAPPERS || tool.name.startsWith("mcp_")) {
            val input = tool.input.orEmpty()
            if (READS.any { it in input }) return true
        }
        return tool.tasks.any { task -> READS.any { it in task.toString() } }
    }

    /** Whether any reply in [messages] read phone data. */
    fun tainted(messages: List<ChatMessage>): Boolean =
        messages.any { message -> message is ChatMessage.Assistant && message.tools.any(::readsPhoneData) }

    /** Addresses that never leave the app and so need no confirm: in-app links and the page's own anchors. */
    fun needsConfirm(uri: String): Boolean {
        val scheme = uri.substringBefore(':', "").lowercase()
        return scheme !in setOf("", "luna", "kyllene", "herald", "hermes")
    }
}
