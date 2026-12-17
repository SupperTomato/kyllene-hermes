package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.phone.access.PhonePerson

/** What the phone-access pages need from the platform: the contact picker and Health Connect's permissions. */
interface PhoneAccessPlatform {
    /** Opens the contact picker (Android 17's own, several people at once, else the classic one); null without one. */
    val pickPeople: (() -> Unit)?

    /** Whether Health Connect still has to allow reading [read] or logging [write] (connector category names). */
    fun healthMissing(read: Set<String>, write: Set<String>): Boolean = false

    /** Asks Health Connect for what [healthMissing] says is missing. */
    fun requestHealth(read: Set<String>, write: Set<String>) {}
}

/** Reads again when the user comes back, so a grant made in Health Connect shows at once. */
@Composable
expect fun rememberPhoneAccessPlatform(onPicked: (List<PhonePerson>) -> Unit): PhoneAccessPlatform
