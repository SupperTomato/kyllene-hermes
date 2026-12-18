package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.core.voice.engines.SpeechModelProblem
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.voice.Kokoro4VoiceHintView
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Settings › Voice › Voice replies with (engines4, kokoro4): the list of voices, This phone's Kokoro card in each of its
 * states, and the voice screen's Kokoro line, in Night and Dawn at phone width and on the 340×350 cover screen.
 */
class Engines4SettingsSnapshotTest {
    private val mb = 1_000_000L
    private val page = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)

    @Composable
    private fun Choice(selected: SpeechOutputSource, detail: String? = null, under: @Composable (SpeechOutputSource) -> Unit = {}) = Kokoro4VoiceChoice(
        "Voice replies with",
        detail,
        "Used by Read aloud, voice chats, Talk and the watch.",
        kokoro4VoiceOptions(SpeechOutputSource.entries),
        selected,
        onSelect = {},
        under = under,
    )

    @Test
    fun drawsTheVoiceChoiceAndThePhoneVoiceCard() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            val phone = magpieLunaSnapshot("engines4-phone-voice-$mode", widthDp = 360, heightDp = 1180, dark = dark) {
                LunaStack(page) {
                    LunaGroup("Speech engines") {
                        // Kokoro's card under This phone, as the page draws it.
                        Choice(SpeechOutputSource.OnPhone) { if (it == SpeechOutputSource.OnPhone) Engines4PhoneVoiceView(Kokoro4Pack.Missing) }
                    }
                    // The card's other states, one at a time as the page shows them.
                    LunaGroup("While it downloads") { Engines4PhoneVoiceView(Kokoro4Pack.Downloading(86 * mb, 215 * mb)) }
                    LunaGroup("Once it’s here") { Engines4PhoneVoiceView(Kokoro4Pack.Ready) }
                    LunaGroup("If the download stops") { Engines4PhoneVoiceView(Kokoro4Pack.Failed(SpeechModelProblem.Network)) }
                }
            }
            assertTrue(phone.length() > 0)
            val hermes = magpieLunaSnapshot("engines4-voice-choice-hermes-$mode", widthDp = 360, heightDp = 520, dark = dark) {
                LunaStack(page) {
                    LunaGroup("Speech engines") {
                        Choice(SpeechOutputSource.Hermes, "Hermes voices replies with its text-to-speech.")
                    }
                }
            }
            assertTrue(hermes.length() > 0)
            val cover = magpieLunaSnapshot("engines4-phone-voice-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                LunaStack(page) {
                    LunaGroup("Speech engines") {
                        Engines4PhoneVoiceView(Kokoro4Pack.Missing, metered = true)
                    }
                }
            }
            assertTrue(cover.length() > 0)
            val coverChoice = magpieLunaSnapshot("engines4-voice-choice-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                LunaStack(page) {
                    LunaGroup("Speech engines") { Choice(SpeechOutputSource.OnPhone) }
                }
            }
            assertTrue(coverChoice.length() > 0)
        }
    }

    @Test
    fun drawsTheVoiceScreensKokoroLine() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            for ((name, width, height, compact) in listOf(
                Shot("kokoro4-voice-hint-$mode", 360, 260, false),
                Shot("kokoro4-voice-hint-cover-$mode", 340, 350, true),
            )) {
                val file = magpieLunaSnapshot(name, widthDp = width, heightDp = height, dark = dark) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Kokoro4VoiceHintView(KokoroState.NotInstalled, compact)
                        Kokoro4VoiceHintView(KokoroState.Downloading(86 * mb, 215 * mb), compact)
                        Kokoro4VoiceHintView(KokoroState.Failed(SpeechModelProblem.Network, null), compact)
                    }
                }
                assertTrue(file.length() > 0)
            }
        }
    }

    private data class Shot(val name: String, val width: Int, val height: Int, val compact: Boolean)
}
