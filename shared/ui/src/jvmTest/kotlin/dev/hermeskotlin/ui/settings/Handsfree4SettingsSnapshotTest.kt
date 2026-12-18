package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Handsfree4Settings
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Settings › Voice › Voice chat › Hands-free calls (handsfree4) in Luna's Night and Dawn: as it comes (all off), and all
 * on with no voice print and no Do Not Disturb access yet, at phone width and on the 340×350 cover screen.
 */
class Handsfree4SettingsSnapshotTest {
    private val on = AppSettings(
        handsfree4 = Handsfree4Settings(
            ownVoiceGate = true,
            roomAsides = true,
            asideJudge = true,
            asideQuietSeconds = 60,
            quietNotificationsInCall = true,
            backchannel = true,
            memoryReview = true,
        ),
    )

    @Test
    fun drawsTheHandsFreeRows() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            // The group as Settings shows it: its own label, nothing written over the shot.
            val file = magpieLunaSnapshot("handsfree4-settings-$mode", widthDp = 360, heightDp = 1250, dark = dark) {
                LunaStack {
                    LunaGroup("Hands-free calls") {
                        Handsfree4SettingsBody(AppSettings(), {}, voicePrint = true, dndGranted = false, onAskDnd = {})
                    }
                }
            }
            assertTrue(file.length() > 0)
            val all = magpieLunaSnapshot("handsfree4-settings-on-$mode", widthDp = 360, heightDp = 1500, dark = dark) {
                LunaStack {
                    LunaGroup("Hands-free calls") {
                        Handsfree4SettingsBody(on, {}, voicePrint = false, dndGranted = false, onAskDnd = {})
                    }
                }
            }
            assertTrue(all.length() > 0)
            val cover = magpieLunaSnapshot("handsfree4-settings-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                LunaStack {
                    LunaGroup("Hands-free calls") {
                        Handsfree4SettingsBody(on, {}, voicePrint = false, dndGranted = false, onAskDnd = {})
                    }
                }
            }
            assertTrue(cover.length() > 0)
            // The desktop: no Voice Match and no Do Not Disturb, so those rows aren't drawn.
            val desktop = magpieLunaSnapshot("handsfree4-settings-desktop-$mode", widthDp = 360, heightDp = 900, dark = dark) {
                LunaStack {
                    LunaGroup("Hands-free calls") {
                        Handsfree4SettingsBody(on, {}, voicePrint = null, dndGranted = null, onAskDnd = {})
                    }
                }
            }
            assertTrue(desktop.length() > 0)
        }
    }
}
