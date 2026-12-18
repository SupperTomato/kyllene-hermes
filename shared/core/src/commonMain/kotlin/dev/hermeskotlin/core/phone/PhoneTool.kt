package dev.hermeskotlin.core.phone

import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.push.PluginUpdate
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.wearlink.WatchScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * An agent tool that runs on this phone. [id] is the tool's name on the gateway (the herald-push plugin's
 * fixed list); [title] and [detail] are what Settings → Phone tools shows by its switch.
 */
enum class PhoneTool(val id: String, val title: String, val detail: String) {
    Battery("phone_battery", "Battery", "The level, whether it's charging, and the time until full."),
    Network("phone_network", "Network", "Wi-Fi, mobile data or offline, whether it's metered, and a VPN."),
    Sound("phone_sound", "Sound", "Do Not Disturb, the ringer and volumes."),
    Alarms("phone_alarm", "Alarms and timers", "Sets one in your clock app."),
    Torch("phone_torch", "Flashlight", "Turns the flashlight on, off, or toggles it."),
    Find("phone_find", "Find my phone", "Rings the alarm sound at full volume, past Do Not Disturb, or buzzes, for a few seconds."),
    ScreenTime("phone_screen_time", "Screen time", "Which apps you used and for how long, screen-on time and unlocks, up to a week back."),
    Open("phone_open", "Open links, maps and apps", "Opens a link, a place, an app or the share sheet."),
    Clipboard("phone_clipboard", "Copy to the clipboard", "Puts text on your clipboard. Never reads what's there."),
    Location("phone_location", "Location", "Where the phone is and the nearest address, as precisely as you allow. While Luna is open, unless you also allow it while closed."),
    Geofences("phone_geofence", "Watched places", "Arriving at or leaving a place sends its message to the chat it was added from. Needs precise location all the time."),
    Calendar("phone_calendar", "Calendar", "Your events in a time range; adds or moves an event."),
    Contacts("phone_contacts", "Contacts", "Looks people up by name, number or email: only their names, numbers and emails, a few at a time."),
    Health("phone_health", "Health", "Steps, sleep and heart rate from Health Connect, as much of it as you allow there. While Luna is open, unless you also allow it while closed."),
    Notify("phone_notify", "Notifications from the agent", "The agent sends you a notification of its own, with a title and how urgent it is; Reply answers in its chat."),
    Music("phone_music", "Music", "Plays a song, artist, album or playlist in your music app, or pauses and skips what plays."),
    Camera("phone_camera", "Camera", "Takes a photo or a short video after a countdown you can cancel, with Luna open, and saves it to your gallery."),
    Record("phone_record_audio", "Record audio", "Records from the microphone, with a notification while it does, up to 30 minutes, for a meeting or a voice note."),
    Sensors("phone_sensors", "Sensors", "Reads the motion, light, pressure, proximity and step sensors once."),
    ShowUi("phone_show_ui", "Screens in the chat (experiment)", "The agent draws a small screen under its reply, with buttons, choices or a form, and waits up to 5 minutes for your tap."),
    // Round 3 (core/phone/tools3): each off until switched on, like the rest.
    Media("phone_media", "Media controls", "Play, pause, skip or go back in whatever plays now, as a headset's buttons do."),
    Speak("phone_speak", "Speak aloud", "Says a short line aloud on the phone, in the voice replies are read with; never in quiet hours or Do Not Disturb."),
    Intent("phone_intent", "Intents and broadcasts", "Starts an app's action or sends a broadcast (Tasker, deep links), only to actions and apps you allowed; asks every time."),
    Photos("phone_photos", "Latest photos", "Lists the newest photos and screenshots, and can send up to three as small previews; asks first."),
    CallLog("phone_call_log", "Call log", "Your recent calls, with the number, name, when and how long; asks first."),
    Compose("phone_compose", "Calls, texts and emails", "Fills in the phone, messages or mail app for you to press Call or Send; asks every time."),
    Wifi("phone_wifi", "Wi-Fi details", "The Wi-Fi network the phone is on and the networks nearby."),
    ScreenRecord("phone_screen_record", "Screen recording", "Records up to 30 seconds of the screen for the agent; asks every time."),
    // Round 3, entry points (core/entry3/Entry3AgentSettings.kt): off like the rest, and every change asks.
    LunaSettings("phone_app_settings", "Luna's settings", "Asks to change the app settings you share under Triggers and shortcuts; asks every time."),
    // Round 4, messages4 (core/messages4): texts, notifications, watch rules and codes; each off like the rest.
    Messages("phone_messages", "Texts", "Searches the texts on the phone (codes masked), and fills in a draft in your messages app for you to send; asks first."),
    Notifications("phone_notifications", "Notifications", "Reads recent notifications from the apps you picked, after the privacy filter (codes, banking and passwords never); asks first."),
    Watch("phone_watch", "Watch rules", "Standing rules the phone checks itself: a notification, a text, or the battery running low. A match alerts you on the phone."),
    OtpReveal("phone_otp_reveal", "Reveal a code", "Shows the agent the newest one-time code, for the purpose it gives, only once you allow it on the phone; asks every time."),
    // Round 4, phonecontrol4 (core/phonecontrol4): the agent drives the screen in sessions the user allows each time.
    Control("phone_control", "Screen control", "Reads the screen, taps, types, swipes and scrolls, through Luna's control service or Shizuku, in a session you allow each time; sending, paying, deleting and installing ask again."),
    // Round 4, phonetools4 (core/phonetools4): the agent's widget board; off like the rest.
    Board("phone_board", "Agent board", "The agent writes a few lines of plain text on a home-screen widget of its own, which stays up to date while Luna is closed."),
    // Round 4, phonetools4: the anti-theft tools (core/phonetools4/AntiTheft.kt). Each acts only once armed in
    // Settings › Phone › Anti-theft, with the theft code set there; every use is recorded and shows a notification.
    TheftPhotos("phone_theft_photos", "Theft photos", "Once armed: silent photos with the front and back cameras, kept on the phone; shows a notification."),
    TheftLocation("phone_theft_location", "Theft location", "Once armed: where the phone is with its Wi-Fi, battery and SIM changes, and a trail of places over time."),
    TheftAudio("phone_theft_audio", "Ambient audio", "Once armed: a short recording of the sound around the phone, kept on the phone; shows a notification."),
    TheftLock("phone_theft_lock", "Lock the phone", "Once armed, and allowed as a device admin: locks the screen at once."),
    TheftResponse("phone_theft_response", "Theft response", "Once armed: photos, location, Wi-Fi and battery in one go, then the lock, for each part whose tool is on."),

    /** Shown under Calls, not with the tools: it rings, as an approval does with [AppSettings.phoneRings]. */
    CallMe(
        "phone_call_me",
        "Hermes can call me",
        "The agent rings you when something can't wait, or when you ask it to call you, from a scheduled job too. " +
            "Answer, and Hermes tells you why on the line. It only ever calls you.",
    ),
    ;

    companion object {
        fun byId(id: String): PhoneTool? = entries.firstOrNull { it.id == id }
    }
}

/** The tools the agent may use now: the ones switched on, while the Phone tools switch itself is on. */
fun AppSettings.enabledPhoneTools(): Set<PhoneTool> =
    if (!phoneTools) emptySet() else phoneToolsOn.mapNotNull(PhoneTool::byId).toSet()

/** The tools with an existing write/action confirmation; read operations never ask. */
val PhoneTool.hasWriteConfirmation: Boolean
    get() = when (this) {
        PhoneTool.Sound, PhoneTool.Alarms, PhoneTool.Open, PhoneTool.Clipboard, PhoneTool.Geofences, PhoneTool.Calendar,
        PhoneTool.Music, PhoneTool.Camera, PhoneTool.Record, PhoneTool.Health, PhoneTool.LunaSettings -> true
        PhoneTool.Battery, PhoneTool.Network, PhoneTool.ScreenTime, PhoneTool.Location,
        PhoneTool.Contacts, PhoneTool.ShowUi, PhoneTool.CallMe, PhoneTool.Torch, PhoneTool.Find,
        PhoneTool.Notify, PhoneTool.Sensors -> false
        else -> dev.hermeskotlin.core.phone.tools3.PhoneTools3.confirms(this)
    }

/** Whether this tool's existing write/action prompt is required. Stale overrides for other tools are ignored. */
fun AppSettings.requiresPhoneToolPermission(tool: PhoneTool): Boolean =
    tool.hasWriteConfirmation && (dev.hermeskotlin.core.phone.tools3.PhoneTools3.alwaysAsks(tool) || phoneToolsAsk[tool.id] ?: true)

/** [tool]'s approval set to [required]; unchanged for a tool that's off or has nothing to approve. */
fun AppSettings.withPhoneToolApproval(tool: PhoneTool, required: Boolean): AppSettings =
    if (!tool.hasWriteConfirmation || tool !in enabledPhoneTools()) this else copy(phoneToolsAsk = phoneToolsAsk + (tool.id to required))

/** An approval or a question rings this phone like a call: its own switch, under the Phone tools switch. */
val AppSettings.ringsForAnswers: Boolean get() = phoneTools && phoneRings

/** Whether [minuteOfDay] (0 to 1439, this phone's clock) falls in quiet hours, when they're on: nothing rings then. */
fun AppSettings.quietNow(minuteOfDay: Int): Boolean = quietHours && inQuietWindow(quietFrom, quietUntil, minuteOfDay)

/**
 * Whether [minute] falls from [from] up to, not including, [until], all minutes into the day. A window whose end is
 * earlier than its start crosses midnight (22:00 to 07:00); one that starts where it ends is empty.
 */
fun inQuietWindow(from: Int, until: Int, minute: Int): Boolean = when {
    from == until -> false
    from < until -> minute in from until until
    else -> minute >= from || minute < until
}

/** "22:00", for [minuteOfDay]. */
fun clockTime(minuteOfDay: Int): String {
    val m = minuteOfDay.mod(MINUTES_A_DAY)
    return "${(m / 60).toString().padStart(2, '0')}:${(m % 60).toString().padStart(2, '0')}"
}

const val MINUTES_A_DAY = 24 * 60

/** Why a tool couldn't do what the agent asked, in words the agent passes on to the user. */
class PhoneToolException(message: String) : Exception(message)

/** Does what the agent asked of the phone. The platform side: Android reads the battery, sets the alarm, … */
interface PhoneToolRunner {
    /**
     * Runs [tool] with the agent's [args] for the chat [session] (empty when the gateway didn't say) and returns
     * the result the agent reads. Throws [PhoneToolException] for anything the agent should be told.
     */
    suspend fun run(tool: PhoneTool, args: JsonObject, session: String): JsonElement

    /** Desktop requests are bound to the socket that delivered them. */
    suspend fun run(tool: PhoneTool, args: JsonObject, session: String, origin: JsonRpcClient?): JsonElement =
        run(tool, args, session)

    suspend fun runCall(args: JsonObject, session: String, owner: WatchScope?): JsonElement =
        run(PhoneTool.CallMe, args, session)
}

/** One time the agent used a phone tool: shown on the Phone tools page, so nothing happens unseen. */
data class PhoneToolUse(val tool: PhoneTool, val atMillis: Long, val error: String?)

/** Where phone tools stand with the gateway, as a line under the Phone tools switch. */
data class PhoneToolsStatus(
    val state: State = State.Off,
    val detail: String? = null,
    /** A newer gateway plugin, waiting for the user to update to it. */
    val update: PluginUpdate? = null,
) {
    enum class State { Off, Offline, Working, NotInstalled, Outdated, On, Failed }
}
