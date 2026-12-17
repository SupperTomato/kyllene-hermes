package dev.hermeskotlin.ui.replycards

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The desktop's browser reaches only the saved gateways, so a video opens in the system browser instead. */
@Composable
internal actual fun ReplyVideoPlayer(page: String, name: String, modifier: Modifier): Boolean = false
