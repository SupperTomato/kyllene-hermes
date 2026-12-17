package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.phone.access.PhonePerson

/** The desktop has no contacts or Health Connect: nothing to pick or allow. */
@Composable
actual fun rememberPhoneAccessPlatform(onPicked: (List<PhonePerson>) -> Unit): PhoneAccessPlatform = remember {
    object : PhoneAccessPlatform {
        override val pickPeople: (() -> Unit)? = null
    }
}
