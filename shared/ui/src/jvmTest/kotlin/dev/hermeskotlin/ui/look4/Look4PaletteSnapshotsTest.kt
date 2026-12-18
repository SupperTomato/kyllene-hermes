package dev.hermeskotlin.ui.look4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.look4.*
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import androidx.compose.runtime.CompositionLocalProvider
import dev.hermeskotlin.ui.settings.LocalLunaSettingsLook
import dev.hermeskotlin.ui.settings.LunaGroup
import kotlin.test.Test

class Look4PaletteSnapshotsTest {
    @Test fun paletteCard() {
        val spec = Look4ThemeSpec("Tidepool", Look4Seeds(16771283, 11487830), Look4Seeds(0x212438, 0xE4896B))
        for (dark in listOf(false, true)) for (cover in listOf(false, true)) {
            magpieLunaSnapshot("look4-palette-$dark-$cover", if (cover) 340 else 412, if (cover) 350 else 640, dark) {
                // The request lives in Settings, apart from the card a reply shows.
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                    Look4PaletteCard(spec, eInk = false, dark = dark, applied = dark, onApply = if (dark) null else ({}), onUndo = if (dark) ({}) else null)
                    CompositionLocalProvider(LocalLunaSettingsLook provides true) {
                        LunaGroup(null) { Look4ThemeRequestRow() }
                    }
                }
            }
        }
    }
}
