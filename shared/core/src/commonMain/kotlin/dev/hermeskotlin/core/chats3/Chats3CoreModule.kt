package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.cache.OfflineCache
import dev.hermeskotlin.core.settings.SettingsStore
import io.ktor.util.date.getTimeMillis
import org.koin.dsl.module

/** The chats3 port's objects: every profile's chats, saved and pinned messages, project briefs, temporary chats… */
val chats3CoreModule = module {
    single { AllProfilesChatsApi(get(), get()) }
    single { SavedMessagesStore(get()) { getTimeMillis() } }
    single { PinnedMessagesStore(get()) { getTimeMillis() } }
    single { ProjectBriefs(get()) }
    single { WorkingFolderMarks(get()) }
    single { OpenChatTabs(get()) }
    single { CachedChatSearch(get()) }
    single { TemporaryChats(get(), get(), getOrNull()) }
    single { ChatPrefetcher(get(), get()) }
    // Private profiles' chats aren't written to the device's copy (Settings › Chats › Private profiles).
    single(createdAtStart = true) {
        val settings = get<SettingsStore>()
        PrivateProfilesGuard { settings.settings.value?.chats3?.privateProfiles.orEmpty() }
            .also { guard -> getOrNull<OfflineCache>()?.let { cache -> cache.skipsProfile = { _, profile -> guard.isPrivate(profile) } } }
    }
}

/**
 * Whether a profile is private: its chats stay in memory only (no saved copy, no outbox), its notifications say no
 * title or text, and the open chat is let go when the phone locks. [names] are profile names; a chat with no profile
 * named runs in the launch profile, which is private when `default` is listed.
 */
class PrivateProfilesGuard(private val names: () -> List<String>) {
    fun isPrivate(profile: String?): Boolean {
        val listed = names()
        if (listed.isEmpty()) return false
        return (profile ?: dev.hermeskotlin.core.profiles.ProfilesApi.DEFAULT) in listed
    }
}
