package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable

/** What Android must allow for an anti-theft tool, asked for only when the user turns that tool on. */
enum class AntiTheftNeed { Camera, Microphone, Location, BackgroundLocation, Overlay, DeviceAdmin, PhoneState }

/** A photo or clip anti-theft kept on the phone: its file [name], what it is, and when. */
data class TheftFile(val name: String, val label: String, val sizeBytes: Long, val photo: Boolean)

/**
 * What the Anti-theft page needs of the phone: Android's permissions and Luna's device-admin lock, and the photos and
 * clips kept on it. Null on the desktop (the page is phone only) and in previews.
 */
interface AntiTheftPhone {
    fun missing(need: AntiTheftNeed): Boolean

    fun request(need: AntiTheftNeed)

    suspend fun files(): List<TheftFile>

    /** Hands one kept file to Android's share sheet: the only way one leaves the phone. */
    fun share(name: String)

    fun deleteAll()
}

/** Refreshed each time the user comes back to the page (from Android's settings, say). */
@Composable
expect fun rememberAntiTheftPhone(): AntiTheftPhone?
