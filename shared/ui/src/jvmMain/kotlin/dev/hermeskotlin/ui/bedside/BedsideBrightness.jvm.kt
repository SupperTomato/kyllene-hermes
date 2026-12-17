package dev.hermeskotlin.ui.bedside

import androidx.compose.runtime.Composable

/** A desktop's display brightness isn't the app's to change: night only dims what bedside mode draws. */
@Composable
actual fun BedsideBrightness(dim: Boolean) = Unit
