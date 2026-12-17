package dev.hermeskotlin.ui.reach

import androidx.compose.runtime.Composable

/** The desktop has no in-app web view for a proxy's login page; the gateway's own sign-ins still work there. */
@Composable
internal actual fun ReachProxySignInButton(gateway: String, onDone: () -> Unit) = Unit
