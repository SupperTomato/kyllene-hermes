package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Composable

// The desktop has no battery saver or animator scale to ask: Luna's slow motion runs.
@Composable
internal actual fun platformLunaMotionAllowed(): Boolean = true
