package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/** What a chosen car (or other Bluetooth audio device) connecting does, with its context trigger on. */
@Serializable
enum class EntryAutomation3CarAction {
    /** A hands-free voice chat starts (Default Call Target), and ends when the device disconnects, if it started it. */
    VoiceChat,

    /** The car trigger's own prompt goes to the agent in a new chat; the reply comes as a notification. */
    Prompt,
}

/**
 * Settings › Phone › Triggers and shortcuts (round 3, entry points and automation): one value at the end of
 * [AppSettings] (`entryAutomation3`). Everything that watches the phone in the background, sends something by itself or
 * lets the agent change the app is off until turned on here; each trigger has its own switch.
 */
@Serializable
data class EntryAutomation3Settings(
    // --- Context triggers (system broadcasts and alarms only, never polling) ---
    /** The phone starting to charge inside the night window ([chargingFrom] to [chargingUntil]) sends [chargingPrompt]. */
    val chargingTrigger: Boolean = false,
    val chargingPrompt: String = "",
    /** Minutes into the day; a window whose end is before its start crosses midnight (21:00 to 02:00). */
    val chargingFrom: Int = 21 * 60,
    val chargingUntil: Int = 2 * 60,
    /** A car's Bluetooth audio connecting does [carAction]. */
    val carTrigger: Boolean = false,
    /** The Bluetooth devices (addresses) that count as the car; empty: any device that says it is car audio or a hands-free kit. */
    val carDevices: List<String> = emptyList(),
    /** The names of [carDevices], as picked, for Settings to show. */
    val carDeviceNames: List<String> = emptyList(),
    val carAction: EntryAutomation3CarAction = EntryAutomation3CarAction.VoiceChat,
    val carPrompt: String = "",
    /** The car disconnecting ends the voice chat the car's connecting started (never one the user started). */
    val carEndOnDisconnect: Boolean = true,
    /** A calendar event ending sends [meetingPrompt], with the event's title. */
    val meetingTrigger: Boolean = false,
    val meetingPrompt: String = "",
    /** How long a trigger stays quiet after it fired. */
    val triggerCooldownMinutes: Int = 30,
    /** A trigger's reply is read aloud as it arrives, besides its notification. */
    val triggerReadAloud: Boolean = false,

    // --- The assistant panel ---
    /**
     * The assistant tells the side key's hold from other gestures: the hold listens (or starts the voice chat, as
     * Assistant launch says); a corner swipe opens the panel quietly, for typing.
     */
    val assistantGestures: Boolean = false,
    /** With [assistantGestures]: a question spoken after the side key's hold takes the screen's text along. */
    val sideKeyScreen: Boolean = false,
    /** Password fields are left out of the screen the assistant reads, one-time codes are masked, and it's capped. */
    val screenPrivacy: Boolean = true,
    /** When Android hands the assistant no screen, it's read once through Kyllene's own accessibility service. */
    val screenReadFallback: Boolean = false,
    /** The panel offers Summarize and Explain this for the screen. */
    val panelChips: Boolean = true,

    // --- Share sheet and launcher ---
    /** Something shared into the app offers one-tap actions (Summarize, Find related, Create a task, …). */
    val shareQuickActions: Boolean = true,
    /** The launcher's long-press menu has Remind me… and Watch this…. */
    val captureShortcuts: Boolean = false,
    /** Pinned and recent chats in the launcher's long-press menu and as direct-share targets; hidden under App lock. */
    val chatShortcuts: Boolean = false,
    /** The home-screen widget has Camera and Photos, straight into a new chat. */
    val widgetCameraPhotos: Boolean = true,
    /** The bot status widget redraws at most this often from the system's own schedule (and on app events). */
    val botWidgetMinutes: Int = 30,

    // --- A chat over other apps ---
    /** A chat can go into picture-in-picture from its menu. */
    val pipChat: Boolean = false,
    /** Leaving the app while a reply is running puts the chat into picture-in-picture. */
    val pipOnLeave: Boolean = false,
    /** A floating chat head over other apps opens a small typed chat (asks for the overlay permission). */
    val floatingChat: Boolean = false,

    // --- Tasker events ---
    /** Tasker profiles can react to a reply finishing or failing, a chat needing the user, a scheduled job's report. */
    val taskerEvents: Boolean = false,
    /** Tasker events carry the reply's text (`%hermes_text`); off, they carry only what happened and where. */
    val taskerEventText: Boolean = false,

    // --- The agent changing the app's settings ---
    /** Hermes may ask to change the settings ticked in [agentSettingsKeys]; each change is shown and confirmed. */
    val agentSettings: Boolean = false,
    val agentSettingsKeys: List<String> = emptyList(),
)
