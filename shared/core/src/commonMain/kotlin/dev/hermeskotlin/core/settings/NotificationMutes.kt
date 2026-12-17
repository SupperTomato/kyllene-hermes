package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.notify3.isChatMutedForNow
import dev.hermeskotlin.core.projects.Project
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Whether a chat's notifications are muted, on its own ([AppSettings.mutedChats]) or through the project it's in
 * ([AppSettings.mutedProjects]), on the gateway in use. A muted chat's finished replies don't notify; what it waits
 * on the user for (an approval, a question) still does, since the turn can't go on without it.
 *
 * A project holds its chats by stored id, so the gateway's project list is read when a muted project could hold the
 * chat, and kept for [PROJECTS_FRESH_MS].
 */
class NotificationMutes(
    private val settings: SettingsStore,
    private val gateways: GatewayRepository,
    /** The gateway's projects for a profile (`projects.tree`); throws when it can't be asked. */
    private val projects: suspend (profile: String?) -> List<Project>,
    private val clock: () -> Long = { getTimeMillis() },
) {
    private val lock = Mutex()
    private val cached = mutableMapOf<Pair<String, String?>, Pair<Long, List<Project>>>()

    /** Whether chat [storedSessionId] in [profile] (null: the launch profile) on the gateway in use is muted. */
    suspend fun muted(storedSessionId: String, profile: String?): Boolean {
        val prefs = settings.settings.value ?: return false
        val gateway = gateways.current()?.url ?: return false
        if (prefs.isChatMuted(gateway, profile, storedSessionId)) return true
        // Muted for an hour or until the morning (Notify3Prefs.kt): over by itself once the time is up.
        if (prefs.isChatMutedForNow(gateway, profile, storedSessionId, clock())) return true
        val prefix = "$gateway#${profile.orEmpty()}#"
        val mutedIds = prefs.mutedProjects.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
        if (mutedIds.isEmpty()) return false
        return projectsOf(gateway, profile).any { it.id in mutedIds && storedSessionId in it.sessionIds }
    }

    private suspend fun projectsOf(gateway: String, profile: String?): List<Project> = lock.withLock {
        val key = gateway to profile
        cached[key]?.let { (at, list) -> if (clock() - at < PROJECTS_FRESH_MS) return@withLock list }
        val list = try {
            projects(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Can't tell: the last list read, else nothing muted by project.
            return@withLock cached[key]?.second.orEmpty()
        }
        cached[key] = clock() to list
        list
    }

    private companion object {
        const val PROJECTS_FRESH_MS = 5 * 60_000L
    }
}
