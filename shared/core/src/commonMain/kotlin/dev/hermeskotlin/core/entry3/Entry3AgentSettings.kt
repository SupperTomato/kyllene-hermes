package dev.hermeskotlin.core.entry3

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.core.settings.VoicePause
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * The app settings Hermes may ask to change (R3-8-10), after Talaria's HermesChanges (MIT): a fixed list of how the app
 * looks and how its voice behaves, nothing more. Only the ones the user ticks are shared, and each change is shown and
 * confirmed on the phone before it applies. Security and privacy settings (App lock, approvals and their confirmations,
 * phone tools and their grants, screen-capture privacy, what notifications show, these settings themselves) and
 * anything that listens or runs in the background are not on the list, so no request can reach them.
 */
class Entry3SharedSetting internal constructor(
    val key: String,
    val title: String,
    val section: String,
    val kind: Kind,
    /** The values a choice takes, as the agent writes them. */
    val choices: List<String> = emptyList(),
    val range: IntRange? = null,
    private val read: (AppSettings) -> String,
    private val write: (AppSettings, String) -> AppSettings,
) {
    enum class Kind { Switch, Choice, Number }

    fun value(settings: AppSettings): String = read(settings)

    /** [settings] with this one set to [raw], or null when [raw] isn't a value it takes. */
    fun set(settings: AppSettings, raw: String): AppSettings? {
        val value = normalize(raw) ?: return null
        return write(settings, value)
    }

    /** [raw] as this setting stores it (`on`/`off`, a choice's name, a number in range), or null. */
    fun normalize(raw: String): String? {
        val v = raw.trim()
        return when (kind) {
            Kind.Switch -> when (v.lowercase()) {
                "on", "true", "yes", "1", "enabled" -> "on"
                "off", "false", "no", "0", "disabled" -> "off"
                else -> null
            }
            Kind.Choice -> choices.firstOrNull { it.equals(v, ignoreCase = true) }
            Kind.Number -> v.toIntOrNull()?.takeIf { range == null || it in range }?.toString()
        }
    }
}

object Entry3AgentSettings {
    private fun switch(key: String, title: String, section: String, get: (AppSettings) -> Boolean, put: (AppSettings, Boolean) -> AppSettings) =
        Entry3SharedSetting(key, title, section, Entry3SharedSetting.Kind.Switch, read = { if (get(it)) "on" else "off" }, write = { s, v -> put(s, v == "on") })

    /** Every setting that can ever be shared, in Settings' order. */
    val ALL: List<Entry3SharedSetting> = listOf(
        Entry3SharedSetting(
            "appearance.theme", "Theme", "Appearance", Entry3SharedSetting.Kind.Choice, ThemeMode.entries.map { it.name.lowercase() },
            read = { it.theme.name.lowercase() },
            write = { s, v -> s.copy(theme = ThemeMode.entries.first { it.name.equals(v, ignoreCase = true) }) },
        ),
        switch("appearance.pure_black", "Pure black in dark mode", "Appearance", { it.pureBlack }) { s, v -> s.copy(pureBlack = v) },
        switch("chat.show_reasoning", "Show reasoning", "Chat", { it.showReasoning }) { s, v -> s.copy(showReasoning = v) },
        switch("chat.show_tool_activity", "Show tool activity", "Chat", { it.showToolActivity }) { s, v -> s.copy(showToolActivity = v) },
        switch("chat.show_timestamps", "Show timestamps", "Chat", { it.showTimestamps }) { s, v -> s.copy(showTimestamps = v) },
        switch("chat.wrap_code", "Wrap long code lines", "Chat", { it.wrapCode }) { s, v -> s.copy(wrapCode = v) },
        switch("chat.reading_mode", "Reading mode", "Chat", { it.readingMode }) { s, v -> s.copy(readingMode = v) },
        switch("chat.link_previews", "Link previews", "Chat", { it.showLinkPreviews }) { s, v -> s.copy(showLinkPreviews = v) },
        switch("chat.suggested_replies", "Suggested replies", "Chat", { it.suggestedReplies }) { s, v -> s.copy(suggestedReplies = v) },
        switch("chat.hide_keyboard_after_send", "Hide the keyboard after sending", "Chat", { it.hideKeyboardAfterSend }) { s, v -> s.copy(hideKeyboardAfterSend = v) },
        Entry3SharedSetting(
            "voice.pause", "Pause before the voice chat answers", "Voice", Entry3SharedSetting.Kind.Choice, VoicePause.entries.map { it.name.lowercase() },
            read = { it.voicePause.name.lowercase() },
            write = { s, v -> s.copy(voicePause = VoicePause.entries.first { it.name.equals(v, ignoreCase = true) }) },
        ),
        switch("voice.short_replies", "Short spoken replies", "Voice", { it.voiceShortReplies }) { s, v -> s.copy(voiceShortReplies = v) },
        switch("voice.keep_screen_on", "Keep the screen on in a voice chat", "Voice", { it.voiceKeepScreenOn }) { s, v -> s.copy(voiceKeepScreenOn = v) },
        switch("voice.cues", "Voice chat sounds", "Voice", { it.voiceCues }) { s, v -> s.copy(voiceCues = v) },
        switch("voice.cut_in", "Cut in while it speaks", "Voice", { it.listenCutIn }) { s, v -> s.copy(listenCutIn = v) },
        switch("voice.smart_pause", "Smart pause", "Voice", { it.listenSmartPause }) { s, v -> s.copy(listenSmartPause = v) },
        switch("voice.read_spoken_replies", "Read replies to spoken messages aloud", "Voice", { it.listenReadSpokenReplies }) { s, v -> s.copy(listenReadSpokenReplies = v) },
        switch("voice.waiting_tone", "Waiting tone in the voice chat", "Voice", { it.voiceWaitingTone }) { s, v -> s.copy(voiceWaitingTone = v) },
        Entry3SharedSetting(
            "voice.call_silence_seconds", "Hang up a live call after this much silence (0 never)", "Voice", Entry3SharedSetting.Kind.Number,
            range = 0..60,
            read = { it.liveCallSilenceSeconds.toString() },
            write = { s, v -> s.copy(liveCallSilenceSeconds = v.toInt()) },
        ),
        switch("sounds.reply_finished", "A sound when a reply finishes", "Sounds", { it.replyFinishedSound }) { s, v -> s.copy(replyFinishedSound = v) },
        switch("sounds.turn_haptics", "Buzzes as a turn goes", "Sounds", { it.turnHaptics }) { s, v -> s.copy(turnHaptics = v) },
    )

    fun byKey(key: String?): Entry3SharedSetting? = ALL.firstOrNull { it.key == key }

    /** The settings shared with Hermes now: none while the switch is off, else the ones ticked. */
    fun shared(settings: AppSettings): List<Entry3SharedSetting> {
        val own = settings.entryAutomation3
        if (!own.agentSettings) return emptyList()
        return ALL.filter { it.key in own.agentSettingsKeys }
    }

    /** What the agent asked: a list, or one change. */
    sealed interface Request {
        data object List : Request
        data class Change(val key: String, val value: String) : Request
    }

    /** How a change ended, as the agent is told. */
    enum class Outcome(val id: String) { Applied("applied"), Refused("refused"), Dismissed("dismissed"), Unchanged("unchanged") }

    /**
     * The checks before a change is put to the user: a shared setting, with a value it takes. Null when it may be asked;
     * else why not, as the agent is told.
     */
    fun refusal(settings: AppSettings, key: String, value: String): String? {
        val setting = byKey(key) ?: return "Kyllene doesn't let Hermes change \"$key\"."
        if (setting !in shared(settings)) return "The user hasn't shared \"${setting.title}\" with Hermes."
        setting.normalize(value) ?: return "\"$value\" isn't a value \"${setting.title}\" takes" + when {
            setting.choices.isNotEmpty() -> " (${setting.choices.joinToString(", ")})."
            setting.range != null -> " (${setting.range.first}–${setting.range.last})."
            else -> " (on or off)."
        }
        return null
    }

    /** The tool's arguments: `{"action":"list"}`, or `{"action":"set","key":…,"value":…}` (set when a key is given). */
    fun parse(args: JsonObject): Request? {
        val action = (args["action"] as? JsonPrimitive)?.contentOrNull?.lowercase()
        val key = (args["key"] as? JsonPrimitive)?.contentOrNull
        val value = (args["value"] as? JsonPrimitive)?.contentOrNull
        return when {
            action == "list" || (action == null && key == null) -> Request.List
            key != null && value != null && (action == null || action == "set") -> Request.Change(key, value)
            else -> null
        }
    }

    /** What `list` tells the agent: each shared setting with its kind, values and value now. */
    fun listJson(settings: AppSettings): JsonObject = buildJsonObject {
        put("settings", buildJsonArray {
            for (s in shared(settings)) add(buildJsonObject {
                put("key", s.key)
                put("title", s.title)
                put("section", s.section)
                put("kind", s.kind.name.lowercase())
                if (s.choices.isNotEmpty()) put("choices", buildJsonArray { s.choices.forEach { add(JsonPrimitive(it)) } })
                s.range?.let { put("min", it.first); put("max", it.last) }
                put("value", s.value(settings))
            })
        })
        put("note", "Each change is shown to the user, who allows or refuses it. Only these settings can be changed.")
    }

    /** What a change tells the agent. */
    fun resultJson(outcome: Outcome, key: String, value: String?, previous: String?, why: String? = null): JsonObject = buildJsonObject {
        put("status", outcome.id)
        put("key", key)
        value?.let { put("value", it) }
        previous?.let { put("previous", it) }
        why?.let { put("reason", it) }
    }
}
