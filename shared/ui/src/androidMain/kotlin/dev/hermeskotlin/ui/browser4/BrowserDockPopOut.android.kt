package dev.hermeskotlin.ui.browser4

import androidx.compose.runtime.Composable

/** A phone has no windows to pop the pane into: it docks or folds to a sheet instead. */
internal actual val browser4PopOutSupported: Boolean = false

@Composable
internal actual fun Browser4PopOutWindow(title: String, onClose: () -> Unit, content: @Composable () -> Unit) = Unit
