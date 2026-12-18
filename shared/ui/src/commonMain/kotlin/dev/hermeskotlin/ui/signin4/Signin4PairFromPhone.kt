package dev.hermeskotlin.ui.signin4

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.gateway.SavedGateway

/**
 * The connect screen's "Sign in from your phone" on the desktop: a QR code the phone scans, the code both screens
 * show, and the sign-in the phone sends once both users confirmed ([onPaired] gets the gateway to open). Nothing on
 * Android, where the phone is the one that sends.
 */
@Composable
internal expect fun Signin4PairFromPhone(onPaired: (SavedGateway) -> Unit)
