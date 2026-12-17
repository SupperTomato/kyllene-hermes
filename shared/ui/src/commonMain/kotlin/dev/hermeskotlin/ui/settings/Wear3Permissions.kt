package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable

/** What a wearable switch asks Android for when it's turned on (wear3), never before. */
enum class Wear3Permission {
    /** Finding and connecting to a Bluetooth device (and, before Android 12, the location that scanning needed). */
    Bluetooth,

    /** The camera, for a photo in a voice chat. */
    Camera,
}

/** Android's permissions for the wearable switches; on the desktop none is granted and none is asked. */
interface Wear3Permissions {
    fun granted(permission: Wear3Permission): Boolean

    /** Asks for [permission]; [then] hears whether it was granted. */
    fun ask(permission: Wear3Permission, then: (Boolean) -> Unit)
}

@Composable
expect fun rememberWear3Permissions(): Wear3Permissions
