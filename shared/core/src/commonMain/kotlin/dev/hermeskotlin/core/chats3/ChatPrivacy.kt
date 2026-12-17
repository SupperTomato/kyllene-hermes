package dev.hermeskotlin.core.chats3

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.koin.mp.KoinPlatform

/** The phone locked (its screen went off): a private profile's open chat is let go. Android says so; elsewhere never. */
object ScreenLockSignal {
    private val _locks = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val locks: SharedFlow<Unit> = _locks.asSharedFlow()

    fun locked() {
        _locks.tryEmit(Unit)
    }
}

/**
 * What a notification may say of a chat: a temporary chat's or a private profile's shows neither its title nor its
 * words. [appProfile] is the profile the app's own chats are in (a notification for one names no profile).
 */
object ChatNotificationVeil {
    @kotlin.concurrent.Volatile var appProfile: String? = null

    enum class Veil { None, Temporary, Private }

    fun of(gateway: String?, profile: String?, storedSessionId: String?): Veil {
        val koin = runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() ?: return Veil.None
        val guard = runCatching { koin.getOrNull<PrivateProfilesGuard>() }.getOrNull()
        if (guard?.isPrivate(profile ?: appProfile) == true) return Veil.Private
        val temporary = runCatching { koin.getOrNull<TemporaryChats>() }.getOrNull() ?: return Veil.None
        val id = storedSessionId ?: return Veil.None
        return if (temporary.chats.value.any { it.sessionId == id && (gateway == null || it.gateway == gateway) }) Veil.Temporary else Veil.None
    }
}
