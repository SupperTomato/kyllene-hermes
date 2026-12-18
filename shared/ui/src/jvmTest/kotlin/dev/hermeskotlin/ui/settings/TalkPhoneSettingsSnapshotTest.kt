package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** Settings › Voice › Voice chat's two Talk rows (round 4), in Luna's Night and Dawn at phone width, off and on. */
class TalkPhoneSettingsSnapshotTest {
    @Test
    fun drawsTheTalkRows() {
        for (dark in listOf(true, false)) {
            val file = magpieLunaSnapshot("talk4-settings-${if (dark) "night" else "dawn"}", widthDp = 360, heightDp = 1180, dark = dark) {
                LunaStack {
                    LunaGroup("Talk, off") { TalkPhoneSettingsRowsBody(AppSettings()) {} }
                    LunaGroup("Talk, on") { TalkPhoneSettingsRowsBody(AppSettings(talkOwnReplyOnly = true, talkHeadsetOutOfView = true)) {} }
                }
            }
            assertTrue(file.length() > 0)
        }
    }
}
