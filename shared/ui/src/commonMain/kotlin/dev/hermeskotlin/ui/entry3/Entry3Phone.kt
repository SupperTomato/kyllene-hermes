package dev.hermeskotlin.ui.entry3

import androidx.compose.runtime.Composable

/** A paired Bluetooth device, as the car trigger's picker lists it: [car] when it says it is car audio or a hands-free kit. */
data class Entry3Device(val address: String, val name: String, val car: Boolean)

/**
 * The phone's side of Settings › Triggers and shortcuts: the permissions each switch needs, asked for only when it's
 * turned on, and the system pages for the overlay and the accessibility service. Null on the desktop.
 */
interface Entry3Phone {
    val bluetoothAllowed: Boolean
    val calendarAllowed: Boolean
    val overlayAllowed: Boolean
    val readerOn: Boolean

    /** The paired devices, or an empty list without the Nearby devices permission. */
    fun pairedDevices(): List<Entry3Device>
    fun askBluetooth()
    fun askCalendar()
    fun openOverlaySettings()
    fun openAccessibilitySettings()
}

@Composable
expect fun rememberEntry3Phone(): Entry3Phone?
