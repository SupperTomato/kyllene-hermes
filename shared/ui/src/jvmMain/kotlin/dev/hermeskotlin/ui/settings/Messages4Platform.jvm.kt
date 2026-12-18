package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable

/** The desktop has no texts or other apps' notifications: the page isn't shown there. */
@Composable
actual fun rememberMessages4Phone(): Messages4Phone? = null
