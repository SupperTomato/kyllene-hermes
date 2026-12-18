package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.ui.magpie.*
import kotlin.test.Test
import kotlin.test.assertTrue

/** Settings › Voice › Voice chat's Talk-on-the-watch rows (round 4), in Night and Dawn, at phone width and the cover. */
class TalkWatch4SettingsSnapshotTest {
    @Test
    fun drawsTheWatchRows() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            val phone = magpieLunaSnapshot("talkwatch4-settings-$mode", widthDp = 360, heightDp = 1100, dark = dark) {
                LunaStack {
                    LunaGroup("Talk on the watch, off") { TalkWatch4SettingsRowsBody(AppSettings()) {} }
                    LunaGroup("Talk on the watch, on") { TalkWatch4SettingsRowsBody(on()) {} }
                }
            }
            assertTrue(phone.length() > 0)
            val cover = magpieLunaSnapshot("talkwatch4-settings-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                LunaStack { LunaGroup("Voice chat") { TalkWatch4SettingsRowsBody(on()) {} } }
            }
            assertTrue(cover.length() > 0)
        }
    }

    private fun on() = AppSettings(readRepliesByEarphones = true, watchWakePhrase = true)
}
