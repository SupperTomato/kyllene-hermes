package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.phone.tools3.PhoneActionTile

/** The desktop has none of the phone's apps: only links, searches, places and copying show (from common code). */
@Composable
internal actual fun rememberPhoneTileRunner(): PhoneTileRunner = remember {
    object : PhoneTileRunner {
        override val mapsByGeo: Boolean = false

        override fun supports(kind: PhoneActionTile.Kind): Boolean = false

        override fun run(tile: PhoneActionTile) = Unit
    }
}
