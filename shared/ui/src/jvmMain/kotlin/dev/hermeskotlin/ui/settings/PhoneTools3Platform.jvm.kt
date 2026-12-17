package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** The desktop asks Android for nothing. */
@Composable
actual fun rememberPhoneTools3Platform(): PhoneTools3Platform = remember {
    object : PhoneTools3Platform {
        override fun missing(need: PhoneTools3Need): Boolean = false

        override fun request(need: PhoneTools3Need) = Unit
    }
}
