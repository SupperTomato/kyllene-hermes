package dev.hermeskotlin.ui.look4

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class Look4PaletteInteractionTest {
    @Test fun applyAndUndoFromTheReply() = runComposeUiTest {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val store = SettingsStore(InMemoryKeyValueStore(), scope)
            val fence = "```luna-theme\nname: Tidepool\nbackground: #151924\naccent: #BB9EEF\n```"
            setContent {
                val settings = store.settings.collectAsState().value ?: AppSettings()
                val renderers = rememberLook4FenceRenderers(DefaultReplyFenceRenderers)
                hermesTheme(AccentPalette.Gold)(MoonlightNight) {
                    CompositionLocalProvider(
                        LocalAppSettings provides settings,
                        LocalLook4ThemeStore provides store,
                        LocalReplyFenceRenderers provides renderers,
                    ) { MarkdownText(fence) }
                }
            }
            onNodeWithText("Tidepool").assertExists()
            runOnIdle { assertFalse(store.settings.value?.appearance3?.customPalette ?: false) }
            onNodeWithText("Apply").performClick()
            runOnIdle { assertTrue(store.settings.value?.appearance3?.customPalette == true) }
            onNodeWithText("Undo").performClick()
            runOnIdle { assertFalse(store.settings.value?.appearance3?.customPalette ?: true) }
        } finally {
            scope.cancel()
        }
    }
}
