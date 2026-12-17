package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.text.contextmenu.builder.TextContextMenuBuilderScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** A desktop has no other apps' text actions. */
@Composable
internal actual fun rememberOtherAppTextActions(): OtherAppTextActions = NoOtherAppTextActions

private object NoOtherAppTextActions : OtherAppTextActions {
    override val dropDefaults: Modifier = Modifier

    override fun TextContextMenuBuilderScope.addAfter(selected: String) = Unit
}
