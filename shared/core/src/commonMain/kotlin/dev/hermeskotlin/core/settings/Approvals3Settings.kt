package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Approvals and calls from Hermes (round 3), kept together in [AppSettings.approvals3]. Nothing here makes approving
 * easier or quieter than before: the countdown and the reminder only tell, slide to approve adds a step, and answering
 * by voice is off until the user turns it on.
 */
@Serializable
data class Approvals3Settings(
    /** A waiting approval or question shows how long until Hermes answers it by itself. */
    val countdown: Boolean = true,
    /** One more notification two minutes before an unanswered approval is denied by itself. */
    val reminder: Boolean = true,
    /** "Allow once" is a slider to drag to its end instead of a button. */
    val slideToApprove: Boolean = false,
    /** Waiting approvals and questions can be listed, read out and answered by voice, each answer read back first. */
    val voiceTriage: Boolean = false,
    /** With the app in Chinese, the gateway's English reasons on approvals are shown in Chinese. */
    val translateReasons: Boolean = true,
)

/** How an Allow is confirmed with the fingerprint, face or screen lock. Deny never asks. */
@Serializable
enum class Approvals3Confirm {
    /** As before: no check beyond the app lock. */
    Off,

    /** The first Allow in each chat's live session asks; later ones there go straight through. */
    FirstInChat,

    /** Every Allow asks, and so does turning approvals Off. */
    EveryAllow,
}

/**
 * This phone's part of approvals and calls, kept in [AppSettings.approvals3Phone] and never restored from a backup:
 * each is about this phone (its fingerprint, its ringtones). Every one is off or empty by default but the missed-call
 * notice.
 */
@Serializable
data class Approvals3PhoneSettings(
    /** Fingerprint, face or screen lock before an Allow (in the app and from a notification). */
    val confirmAllow: Approvals3Confirm = Approvals3Confirm.Off,
    /** The app lock covers the app as soon as the screen turns off, not after a minute away. */
    val lockOnScreenOff: Boolean = false,
    /** A call the agent places is answered by itself after this many seconds; 0 never. */
    val autoAnswerSeconds: Int = 0,
    /** The ringtone of calls from Hermes (a content URI); null for the phone's own ringtone. */
    val callRingtone: String? = null,
    /** A ringtone per bot (profile name → content URI), over [callRingtone]. */
    val botRingtones: Map<String, String> = emptyMap(),
    /** An agent call that rings out leaves a "Missed call" notification with Call back. */
    val missedCallNotices: Boolean = true,
)
