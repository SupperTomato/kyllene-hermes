package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable

/** A desktop has no UnifiedPush distributors: Luna keeps its own stream there. */
@Composable
internal actual fun rememberPushDistributors(): List<PushDistributorChoice> = emptyList()
