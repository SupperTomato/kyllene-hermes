package dev.hermeskotlin.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** What the desktop host read from the system ([SystemAccent]), if anything. */
@Composable
internal actual fun platformSystemAccent(): Color? = SystemAccent.color
