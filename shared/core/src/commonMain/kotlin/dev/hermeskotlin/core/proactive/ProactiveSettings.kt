package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.settings.AppSettings
import kotlinx.serialization.Serializable

/** Where Home panels come from: the home-dashboard plugin, a folder on the gateway, a web address, or the first that answers. */
@Serializable
enum class ProactivePanelSource { Auto, Plugin, Folder, Url }

/**
 * The proactive assistant's settings, kept together in [AppSettings.proactive] so they take one field there. Everything
 * that runs a model without being asked (recaps, the summary across bots, the ideas feed) is off until switched on.
 */
@Serializable
data class ProactiveSettings(
    /** Hours a chat must go unopened on this device before opening it offers \"where we left off\"; 0 is off. */
    val recapAfterHours: Int = 0,
    /** A recap written as the chat opens is read aloud at once, as well as offered with Play. */
    val recapSpeak: Boolean = false,
    /**
     * The model the recaps, the summary across bots and the ideas feed are written with, and its provider. Null uses
     * the assistant panel's faster model when one is set, otherwise the bot's own.
     */
    val summaryModel: String? = null,
    val summaryProvider: String? = null,
    /** The strip above the chat list that sums up what the chosen bots did. */
    val overview: Boolean = false,
    /** The bots (profile names) the strip reads; empty reads every bot. */
    val overviewBots: List<String> = emptyList(),
    /** The strip is told what is waiting on the user (approvals, questions), and leads with it. */
    val overviewWaiting: Boolean = true,
    /** At most one summary in this many minutes, however often the list is looked at. */
    val overviewGapMinutes: Int = 30,
    /** Where Home panels come from. */
    val panelSource: ProactivePanelSource = ProactivePanelSource.Auto,
    /** The gateway folder holding one JSON file per panel ([ProactivePanelSource.Folder]). */
    val panelFolder: String = PROACTIVE_PANEL_FOLDER,
    /** A web address answering panel JSON ([ProactivePanelSource.Url]); its token is kept apart, in the device's store. */
    val panelUrl: String = "",
    /** The panel the home-screen panel widget shows, by id. */
    val pinnedPanel: String? = null,
    /** The ideas feed: a few cards a day, written from the chats allowed below. */
    val ideas: Boolean = false,
    /** The chats the ideas feed may read, as [proactiveChatRef]; none until the user picks some. */
    val ideasChats: List<String> = emptyList(),
    /** At most one ideas run in this many hours. */
    val ideasEveryHours: Int = 8,
    /** Ticking a task in an Inbox report writes it back to the note the report names (when it can). */
    val tasksWriteBack: Boolean = true,
    /** Check-ins and the brief notify when they speak up (their own category; quiet hours and the daily cap apply). */
    val notifyCheckIns: Boolean = true,
)

/** A chat as the settings name it: its profile (blank for the one the gateway was launched as) and stored id. */
fun proactiveChatRef(profile: String?, sessionId: String): String = "${profile.orEmpty()}:$sessionId"

/** The profile and session of a [proactiveChatRef]. */
fun proactiveChatOf(ref: String): Pair<String?, String>? {
    val at = ref.indexOf(':')
    if (at < 0 || at == ref.lastIndex) return null
    return ref.substring(0, at).ifBlank { null } to ref.substring(at + 1)
}

/** The default panels folder, as the home-dashboard plugin's convention has it. */
const val PROACTIVE_PANEL_FOLDER = "~/.hermes/panels"

/** The recap's choices, in hours; 0 is off. */
val PROACTIVE_RECAP_CHOICES = listOf(0, 1, 4, 8, 24, 72)

/** A model to write summaries with: [model] and [provider] both, or neither (the bot's own). */
data class ProactiveModel(val model: String?, val provider: String?)

/** The model summaries use: the one picked for them, else the assistant panel's faster model, else the bot's own. */
fun AppSettings.proactiveSummaryModel(): ProactiveModel {
    val own = proactive
    if (own.summaryModel != null && own.summaryProvider != null) return ProactiveModel(own.summaryModel, own.summaryProvider)
    val panel = assistantModel
    if (panel?.model != null && panel.provider != null) return ProactiveModel(panel.model, panel.provider)
    return ProactiveModel(null, null)
}
