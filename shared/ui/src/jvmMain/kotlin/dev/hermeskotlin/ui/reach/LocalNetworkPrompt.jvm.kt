package dev.hermeskotlin.ui.reach

import androidx.compose.runtime.Composable

/** The desktop never holds the local network back, so there's nothing to ask. */
@Composable
internal actual fun rememberReachLocalNetworkRequest(): ((onResult: (Boolean) -> Unit) -> Unit)? = null

@Composable
internal actual fun rememberReachAppSettings(): (() -> Unit)? = null
