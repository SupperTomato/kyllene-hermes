package dev.hermeskotlin.ui

import androidx.compose.ui.platform.UriHandler

/**
 * A link handler that can also hand a page to the user's browser app, past the in-app tab: a separate Hermes Webapp
 * address (GenUI's dashboards) needs the browser's own sign-in, which a Custom Tab doesn't keep.
 */
interface SystemBrowserUriHandler : UriHandler {
    fun openInSystemBrowser(uri: String)
}
