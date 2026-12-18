package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable

/** The desktop has no anti-theft: the page isn't shown there. */
@Composable
actual fun rememberAntiTheftPhone(): AntiTheftPhone? = null
