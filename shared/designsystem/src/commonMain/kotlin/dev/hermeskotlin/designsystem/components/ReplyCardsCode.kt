package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle

/**
 * A reply's code block exactly as a fence with no renderer draws it (label, colours, Copy): for the cards drawn from a
 * fence (diagrams, charts, artifacts) to show their source on a tap, and to fall back to when they can't draw it.
 */
@Composable
fun ReplyCardsCodeBlock(code: String, language: String?, style: TextStyle) = CodeBlock(code, language, style)
