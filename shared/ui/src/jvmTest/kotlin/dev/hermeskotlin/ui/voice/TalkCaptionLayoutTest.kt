package dev.hermeskotlin.ui.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.HermesLook
import dev.hermeskotlin.designsystem.LocalAccentPalette
import dev.hermeskotlin.designsystem.components.LocalLunaMotion
import dev.hermeskotlin.designsystem.MoonlightDawn
import dev.hermeskotlin.designsystem.MoonlightNight
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.ui.ProvideAppLanguage
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class TalkCaptionLayoutTest {
    @Test
    fun nightCoverShowsTheCaptionBesideUsableControls() = coverShowsCaption("Night", MoonlightNight)

    @Test
    fun dawnCoverShowsTheCaptionBesideUsableControls() = coverShowsCaption("Dawn", MoonlightDawn)

    @Test
    fun normalPhoneAtLargeTextShowsBothSpeakers() {
        for ((name, scheme) in listOf("Night" to MoonlightNight, "Dawn" to MoonlightDawn)) {
            runSkikoComposeUiTest(size = Size(360f, 880f), density = Density(1f, fontScale = 1.3f)) {
                setContent {
                    TalkFixture(scheme, VoiceChatState(VoicePhase.Speaking, caption = REPLY, captionIsVoice = true), heard = NARA)
                }
                val user = visibleCaption("$name 130% user", NARA, "Nara")
                val reply = visibleCaption("$name 130% reply", REPLY, "Kyoto")
                assertTrue(user.bottom < reply.top, "Captions must follow conversation order: $user, $reply")
                checkControlsBelow(reply, "Skip the reply")
            }
        }
    }

    private fun coverShowsCaption(name: String, scheme: ColorScheme) = runSkikoComposeUiTest(size = Size(340f, 350f), density = Density(1f)) {
        val state = mutableStateOf(VoiceChatState(VoicePhase.Listening, level = 0.2f, caption = NARA))
        setContent {
            TalkFixture(scheme, state.value)
        }
        val bounds = visibleCaption("$name cover user", NARA, NARA)
        checkControlsBelow(bounds, "Type instead")

        runOnIdle { state.value = VoiceChatState(VoicePhase.Speaking, caption = REPLY, captionIsVoice = true) }
        val reply = visibleCaption("$name cover reply", REPLY, REPLY)
        checkControlsBelow(reply, "Skip the reply")
    }

    private fun SkikoComposeUiTest.visibleCaption(case: String, caption: String, visibleWords: String): Rect {
        val node = onNodeWithText(caption, substring = true, useUnmergedTree = true)
        val text = node.fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { layoutAction ->
            layoutAction(layouts)
            Unit
        }
        val layout = layouts.single()
        val bounds = text.boundsInRoot
        val offset = text.positionInRoot
        val rendered = layout.layoutInput.text.text
        val first = rendered.indexOf(visibleWords)
        val last = first + visibleWords.length - 1
        assertTrue(bounds.width > 0f && bounds.height > 0f && layout.lineCount > 0,
            "$case caption has no visible area: $bounds, measured ${layout.size}, lines ${layout.lineCount}")
        assertTrue(first >= 0 && last < layout.getLineEnd(layout.getLineForOffset(last), visibleEnd = true),
            "$case caption omits required words: $bounds, measured ${layout.size}")
        val local = (first..last).filterNot { rendered[it].isWhitespace() }.map(layout::getBoundingBox)
        val words = Rect(
            offset.x + local.minOf { it.left }, offset.y + local.minOf { it.top },
            offset.x + local.maxOf { it.right }, offset.y + local.maxOf { it.bottom },
        )
        println("Talk caption $case: text=$bounds, words=$words dp")
        assertTrue(words.width > 0f && words.height >= 14f &&
            words.left >= bounds.left - 1f && words.right <= bounds.right + 1f &&
            words.top >= bounds.top - 1f && words.bottom <= bounds.bottom + 1f,
            "$case caption words $words are clipped by $bounds")
        return words
    }

    private fun SkikoComposeUiTest.checkControlsBelow(words: Rect, alternateAction: String) {
        for (name in listOf("Hands-free", "Push to talk", "Talk")) {
            val bounds = onNode(hasText(name) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.top >= words.bottom && bounds.height >= 48f && bounds.width >= 48f, "$name: $bounds over $words")
        }
        for (name in listOf("Mute", "Hide captions", alternateAction, "End voice chat")) {
            val bounds = onNode(hasContentDescription(name) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.top >= words.bottom && bounds.height >= 48f && bounds.width >= 48f, "$name: $bounds over $words")
        }
    }

    @Composable
    private fun TalkFixture(scheme: ColorScheme, state: VoiceChatState, heard: String? = null) {
        ProvideAppLanguage("en") {
            hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme) {
                CompositionLocalProvider(LocalLunaMotion provides false, LocalAccentPalette provides AccentPalette.Gold) {
                    VoiceScreen(
                        active = true,
                        chatTitle = "Trip to Kyoto",
                        state = state,
                        lastReply = null,
                        captions = true,
                        onToggleCaptions = {},
                        onMinimize = {},
                        onSkip = {},
                        onMute = {},
                        onEnd = {},
                        onType = {},
                        onInputMode = {},
                        heard = heard,
                        mobileControls = true,
                    )
                }
            }
        }
    }

    private companion object {
        const val NARA = "Could we swap Day 2 for Nara instead? We'd like to see the deer."
        const val REPLY = "The train to Kyoto leaves at noon."
    }
}
