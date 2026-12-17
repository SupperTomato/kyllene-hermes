package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable

/** Something Android must allow before a round-3 tool's choice can work; asked only when the user turns it on. */
enum class PhoneTools3Need { ExactAlarms, FullScreen, CallPhone, SendSms }

/** Whether the phone still needs [PhoneTools3Need]s, and the way to ask for one. Nothing is ever needed on the desktop. */
interface PhoneTools3Platform {
    fun missing(need: PhoneTools3Need): Boolean

    fun request(need: PhoneTools3Need)
}

/** The platform's, refreshed each time the user comes back to the page (from Android's settings, say). */
@Composable
expect fun rememberPhoneTools3Platform(): PhoneTools3Platform
