package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneTool

/**
 * The round-3 phone tools as the rest of the phone-tools code sees them: whether one asks before it acts, whether it
 * asks every time (timed approvals never cover it and its approval can't be turned off), and the grant an agent needs
 * for it on the Agents' access page. Each is off until the user switches it on in Settings → Phone tools.
 */
object PhoneTools3 {
    /** The round-3 tools, in the order Settings lists them. */
    val TOOLS: List<PhoneTool> = listOf(PhoneTool.Media, PhoneTool.Speak, PhoneTool.Intent, PhoneTool.Photos, PhoneTool.CallLog, PhoneTool.Compose, PhoneTool.Wifi, PhoneTool.ScreenRecord,
        // Round 3, entry points: Hermes asking to change the app's own settings (core/entry3/Entry3AgentSettings.kt).
        PhoneTool.LunaSettings,
        // Round 4, messages4 (core/messages4): reading texts, notifications after the privacy filter, watch rules, a code's reveal.
        PhoneTool.Messages,
        PhoneTool.Notifications,
        PhoneTool.Watch,
        PhoneTool.OtpReveal,
        // Round 4, phonecontrol4 (core/phonecontrol4): screen control, each session asked.
        PhoneTool.Control,
        // Round 4, phonetools4 (core/phonetools4): the agent's board widget and the anti-theft tools.
        PhoneTool.Board,
        PhoneTool.TheftPhotos, PhoneTool.TheftLocation, PhoneTool.TheftAudio, PhoneTool.TheftLock, PhoneTool.TheftResponse,
    )

    /** Whether [tool] asks before it acts (its approval switch shows under it). */
    fun confirms(tool: PhoneTool): Boolean = when (tool) {
        PhoneTool.Media -> false
        PhoneTool.Speak -> false
        PhoneTool.Intent -> true
        PhoneTool.Photos -> true
        PhoneTool.CallLog -> true
        PhoneTool.Compose -> true
        PhoneTool.Wifi -> false
        PhoneTool.ScreenRecord -> true
        PhoneTool.LunaSettings -> true
        PhoneTool.Messages, PhoneTool.Notifications, PhoneTool.Watch, PhoneTool.OtpReveal -> true
        PhoneTool.Control -> true
        // Anti-theft asks first by default; a lost phone needs asking turned off, which "always asks" would forbid.
        PhoneTool.TheftPhotos, PhoneTool.TheftLocation, PhoneTool.TheftAudio, PhoneTool.TheftLock, PhoneTool.TheftResponse -> true
        else -> false
    }

    /**
     * Whether every use of [tool] asks, whatever was allowed for a while, with no switch to stop it asking: it reaches
     * other people or apps (a call, a text, an email, an intent) or records the screen.
     */
    fun alwaysAsks(tool: PhoneTool): Boolean = tool in ALWAYS_ASK

    private val ALWAYS_ASK: Set<PhoneTool> get() = setOf(PhoneTool.Intent, PhoneTool.Compose, PhoneTool.ScreenRecord, PhoneTool.LunaSettings, PhoneTool.OtpReveal, PhoneTool.Control)

    /** The grant an agent the user set up on the Agents' access page needs for [tool]; herald-push only. */
    fun grantFor(tool: PhoneTool): String? = if (tool in TOOLS) GRANT_PREFIX + tool.id.removePrefix("phone_") else null

    /** The grants [grantFor] names, in the order the Agents' access page lists them. */
    val GRANTS: List<String> get() = TOOLS.mapNotNull(::grantFor)

    /** The round-3 tool a grant is for. */
    fun toolForGrant(grant: String): PhoneTool? = TOOLS.firstOrNull { grantFor(it) == grant }

    /** Kept apart from the connector's grants (`calendar.read` and the like): the connector never hears of these. */
    const val GRANT_PREFIX = "kyllene."
}
