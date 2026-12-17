package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import dev.hermeskotlin.ui.LocalAppSettings

/**
 * Reading mode (Settings › Chat): a quieter transcript for reading. Under it, the chat leaves out timestamps, token
 * usage and the pet, draws no wallpaper, starts a short conversation at the top and folds a running turn's tool steps
 * into one line. The other chat settings stay as they are, for when it's turned off.
 */
@Composable
fun ReadingModeChat(content: @Composable () -> Unit) {
    val settings = LocalAppSettings.current
    if (!settings.readingMode) return content()
    val quiet = remember(settings) { settings.copy(showTimestamps = false, showUsage = false, showPet = false) }
    CompositionLocalProvider(LocalAppSettings provides quiet, content = content)
}
