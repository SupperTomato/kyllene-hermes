package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable

/** A permission messages4 asks for when the user turns its feature on. */
enum class Messages4Need { ReadSms, ReceiveSms, SendSms }

/**
 * What the Messages and notifications page needs of the phone: notification access, the SMS permissions, the apps to
 * pick from. Null on the desktop (the page is phone only) and in previews.
 */
interface Messages4Phone {
    /** Whether Android lets Luna's notification listener read notifications. */
    val listenerOn: Boolean

    fun openListenerSettings()

    fun missing(need: Messages4Need): Boolean

    fun request(need: Messages4Need)

    /** The apps a person can open, as (package, name), by name. */
    suspend fun apps(): List<Pair<String, String>>

    /** [app]'s name, or the package when it isn't installed. */
    fun label(app: String): String
}

/** Refreshed each time the user comes back to the page (from Android's settings, say). */
@Composable
expect fun rememberMessages4Phone(): Messages4Phone?
