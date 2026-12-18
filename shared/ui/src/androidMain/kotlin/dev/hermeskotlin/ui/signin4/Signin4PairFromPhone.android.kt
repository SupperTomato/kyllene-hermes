package dev.hermeskotlin.ui.signin4

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.gateway.SavedGateway

/** The phone sends the sign-in (Settings › Account › Sign in a computer); it never takes one this way. */
@Composable
internal actual fun Signin4PairFromPhone(onPaired: (SavedGateway) -> Unit) = Unit
