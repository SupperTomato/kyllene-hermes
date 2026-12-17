package dev.hermeskotlin.ui

import androidx.compose.runtime.Composable

/** A desktop window has no hinge. */
@Composable
internal actual fun rememberFoldHinge(): FoldHinge? = null
