package dev.hermeskotlin.ui.proactive

/**
 * What only the phone can do for the proactive pages: run a saved mini-app full screen in its locked-down WebView, pin
 * it to the launcher through Android's own pin prompt, and draw the home-screen widgets again. Registered by the
 * Android app; a desktop has none, and the pages say so where it matters.
 */
interface ProactivePlatform {
    /** Opens mini-app [id] full screen. */
    fun runApp(id: String)

    /** Asks the launcher to pin [id] as an icon named [title]; false when the launcher can't pin. */
    fun pinApp(id: String, title: String): Boolean

    /** The brief or panel the widgets show changed: draw them again. */
    fun refreshWidgets()
}
