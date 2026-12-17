package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The desktop draws no page in the pane: it offers the system browser, and declines the agent's page questions. */
@Composable
internal actual fun PreviewWebView(url: String, version: Int, controller: PreviewController, host: String, modifier: Modifier) = Unit

internal actual val previewPageViewAvailable: Boolean = false
