package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Spoken4PrefixRule
import dev.hermeskotlin.core.settings.Spoken4Settings
import dev.hermeskotlin.core.voice.Spoken4QueueEntry
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.voice.ReadAloudState
import dev.hermeskotlin.ui.voice.Spoken4Decision
import dev.hermeskotlin.ui.voice.Spoken4DecisionCard
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

class Spoken4SnapshotTest {
    @Test
    fun listeningSettingsAndDecisionOnBothScreens() {
        val rule = Spoken4PrefixRule("Quick", "Keep it brief", bot = "research")
        val settings = AppSettings(spoken4 = Spoken4Settings(prefixRules = listOf(rule), goAhead = true))
        val entry = Spoken4QueueEntry("https://fixture.example", "research", "sample", listOf("The footpath opens in spring.", "The bridge is ready."), 1)
        for (dark in listOf(true, false)) for (width in listOf(360, 340)) {
            val height = if (width == 340) 350 else 740
            val suffix = "${if (dark) "night" else "dawn"}-$width"
            assertTrue(magpieLunaSnapshot("spoken4-listening-$suffix", width, height, dark = dark) {
                LunaGroup(null, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Spoken4ListeningRows(settings, {}, listOf(entry), entry, ReadAloudState(key = entry.key), true,
                        play = {}, pause = {}, resume = {}, stop = {}, remove = {})
                }
            }.length() > 0)
            assertTrue(magpieLunaSnapshot("spoken4-prefix-$suffix", width, height, dark = dark) {
                LunaGroup(null, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { Spoken4RuleEditor(rule, {}, {}) }
            }.length() > 0)
            assertTrue(magpieLunaSnapshot("spoken4-decision-$suffix", width, height, dark = dark) {
                Box(Modifier.padding(16.dp)) { Spoken4DecisionCard(Spoken4Decision("Send the final agenda to the project team.")) }
            }.length() > 0)
        }
    }
}
