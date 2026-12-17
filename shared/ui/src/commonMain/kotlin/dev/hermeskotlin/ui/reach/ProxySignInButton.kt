package dev.hermeskotlin.ui.reach

import androidx.compose.runtime.Composable

/**
 * "Sign in to the proxy": the login page of a proxy in front of [gateway] (Authelia, TinyAuth, Authentik), opened in
 * the app for a limited time and kept to web pages; once it lands back on the gateway, the proxy's cookies go into the
 * gateway's cookie jar ([dev.hermeskotlin.core.reach.ReachProxySignIn]) and [onDone] runs. Nothing where the platform
 * has no web view for it (the desktop).
 */
@Composable
internal expect fun ReachProxySignInButton(gateway: String, onDone: () -> Unit)
