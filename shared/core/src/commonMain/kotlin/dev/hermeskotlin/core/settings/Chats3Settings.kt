package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/** Which chats a background refresh keeps on the device before they're opened. */
enum class Chats3Prefetch {
    Off,

    /** Every pinned chat. */
    Pinned,

    /** Every pinned chat and the five newest others. */
    PinnedAndRecent,
}

/**
 * Settings of the chats3 port, kept together in [AppSettings.chats3] so they take one field there: a fresh chat after a
 * pause, private profiles, the open-chats tabs and the session rail.
 */
@Serializable
data class Chats3Settings(
    /** Opening the app (or coming back to it) this many minutes after the open chat's last message starts a new chat; 0 is off. */
    val freshAfterPauseMinutes: Int = 0,
    /**
     * Profiles (by name; `default` is the default one) whose chats stay in memory only: no copy on the device, the open
     * chat let go when the phone locks, and their notifications without title or text.
     */
    val privateProfiles: List<String> = emptyList(),
    /** The chats opened lately as tabs above the chat. */
    val chatTabs: Boolean = false,
    /** A narrow rail of chat avatars beside the open chat, where there's room. */
    val sessionRail: Boolean = false,
)

/** Background refresh of chats not yet opened, by how the phone is connected (Settings › Chats). Phone only. */
@Serializable
data class Chats3PrefetchSettings(
    val wifi: Chats3Prefetch = Chats3Prefetch.Off,
    val mobile: Chats3Prefetch = Chats3Prefetch.Off,
)

/** The pause choices Settings offers, in minutes; 0 is off. */
val CHATS3_PAUSE_CHOICES = listOf(0, 30, 60, 120, 240, 480)
