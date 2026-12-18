package dev.hermeskotlin.core.messages4

import kotlinx.serialization.Serializable

/**
 * Messages and notifications for the agent (round 4, messages4), kept together in `AppSettings.messages4` so they take
 * one field there. Everything is off or empty by default and never comes from a backup (the field is device-local):
 * each needs the user's say-so and, on Android, a permission or notification access on this phone.
 *
 * The four phone tools themselves (Messages, Notifications, Watch rules, Reveal a code) are switched on with the other
 * phone tools (`phoneToolsOn`); what's here is how far they reach.
 */
@Serializable
data class Messages4Settings(
    // --- [161] The Messages tool: texts on the phone ---
    /** How many days back the Messages tool may search the phone's texts. */
    val smsDays: Int = DEFAULT_SMS_DAYS,
    /**
     * Keep a copy of recent texts on the gateway, for the agent to search while the phone is away: 0 keeps none (the
     * default), else the days the gateway keeps each one before it deletes it. Needs the herald-push patch.
     */
    val smsKeepDays: Int = 0,

    // --- Privacy for everything below ---
    /** Message text never reaches the model: the agent gets who, when and facts drawn from the text (R3-32-12). */
    val textPrivate: Boolean = false,
    /** The agent may ask to see a one-time code, which the user then allows on the phone each time (R3-32-5). */
    val otpReveal: Boolean = false,

    // --- [R3-18-6] Notifications the agent may read (the Notifications tool), after the privacy filter ---
    /** The apps whose notifications the Notifications tool may read; none until the user picks some. */
    val readApps: List<String> = emptyList(),
    /** Words that keep a notification from the agent, on top of the built-in ones (codes, banking). */
    val blockWords: List<String> = emptyList(),

    // --- [B5] Suggested replies for other apps' messages ---
    val replies: Boolean = false,
    /** The messaging apps whose new messages Hermes drafts a reply for. */
    val replyApps: List<String> = emptyList(),

    // --- [C10] Forward chosen apps' notifications to the agent ---
    val forward: Boolean = false,
    /** Package to how much of each notification is forwarded ([ForwardMode] wire names); an app not here isn't. */
    val forwardApps: Map<String, String> = emptyMap(),
    /** The profile the forwarded notifications go to (null: the one Luna is on when the first goes). */
    val forwardProfile: String? = null,
    /** How long a notification waits on the phone for the gateway before it's dropped: 2, 15 or 60 minutes. */
    val forwardKeepMinutes: Int = 15,

    // --- [R3-32-4] Watch rules ---
    /** A watch rule that asks for it may tell the agent when it fires; off, every rule only alerts on the phone. */
    val watchTellAgent: Boolean = false,

    // --- [R3-33-7] Text Hermes by SMS from a trusted number ---
    val relay: Boolean = false,
    /** The one number whose texts go to Hermes. */
    val relayNumber: String = "",
    /** Each reply by text is asked on the phone first; off, replies go to [relayNumber] by themselves (within the limit). */
    val relayAskFirst: Boolean = true,
    /** Texts Luna may send in a day, Hermes's replies and the agent's own texts together. */
    val smsDailyLimit: Int = DEFAULT_SMS_DAILY_LIMIT,
) {
    /** How [app]'s notifications are forwarded, or null when they aren't. */
    fun forwardMode(app: String): ForwardMode? = forwardApps[app]?.let(ForwardMode::byWire)

    companion object {
        const val DEFAULT_SMS_DAYS = 7
        val SMS_DAY_CHOICES = listOf(1, 2, 7, 14, 30)
        val SMS_KEEP_CHOICES = listOf(0, 1, 2, 7, 14)
        val FORWARD_KEEP_CHOICES = listOf(2, 15, 60)
        const val DEFAULT_SMS_DAILY_LIMIT = 10
        val SMS_LIMIT_CHOICES = listOf(3, 10, 25, 50)
    }
}

/** How much of a forwarded notification goes to the agent. */
enum class ForwardMode(val wire: String) {
    /** Which app, when, and the sender's name (the notification's title only for a conversation). */
    Metadata("meta"),

    /** Also the notification's title. */
    Title("title"),

    /** Also its text (still masked for codes, and dropped while [Messages4Settings.textPrivate] is on). */
    Full("full"),
    ;

    companion object {
        fun byWire(wire: String): ForwardMode? = entries.firstOrNull { it.wire == wire }
    }
}
