package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings

/** A desktop has no phone voice, bubble or notifications to read: nothing more. */
@Composable
internal actual fun ColumnScope.VoiceOutputPlatformSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) = Unit
