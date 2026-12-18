package dev.hermeskotlin.ui.look4

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.look4.Look4AvatarModel
import dev.hermeskotlin.core.look4.Look4Settings
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.settings.LocalLunaSettingsLook
import dev.hermeskotlin.ui.settings.LunaGroup
import kotlin.test.Test

class Look4AvatarSnapshotsTest {
    @Test fun talkingAvatarAndModelSettings() {
        val state = AppSettings(look4 = Look4Settings(avatar = true))
        for (dark in listOf(false, true)) for (cover in listOf(false, true)) {
            magpieLunaSnapshot("look4-avatar-$dark-$cover", if (cover) 340 else 412, if (cover) 350 else 420, dark) {
                Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    CompositionLocalProvider(LocalLunaSettingsLook provides true) {
                        LunaGroup(null) { Look4AvatarRows(state) {} }
                    }
                    Look4Avatar(state.look4.avatarModel, 112.dp) { 0.8f }
                }
            }
        }
    }
}
