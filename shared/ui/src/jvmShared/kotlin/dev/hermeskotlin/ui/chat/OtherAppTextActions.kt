package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.text.contextmenu.builder.TextContextMenuBuilderScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Other apps' actions on selected text (a phone's "Ask ChatGPT", "Create a study guide"). Compose lists them
 * above the ones the app appends, so a reply's selection menu drops Compose's and adds them back after its own.
 */
internal interface OtherAppTextActions {
    /** Leaves out the ones Compose adds itself. */
    val dropDefaults: Modifier

    /** Adds them, under the app's own, for [selected]. */
    fun TextContextMenuBuilderScope.addAfter(selected: String)
}

@Composable
internal expect fun rememberOtherAppTextActions(): OtherAppTextActions
