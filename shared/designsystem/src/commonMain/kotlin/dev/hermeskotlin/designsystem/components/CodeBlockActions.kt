package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * An extra action in a reply code block's header, before its Copy (sensitive-control's "Run in Termux on this phone"):
 * drawn with the block's code and fence language once the block has finished streaming. Null: none, as before.
 */
val LocalCodeBlockAction = staticCompositionLocalOf<(@Composable (code: String, language: String?) -> Unit)?> { null }
