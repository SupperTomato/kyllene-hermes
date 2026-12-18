package dev.hermeskotlin.android

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Upstream #703's InAppBrowserTest addition: a separate Webapp address goes to the browser app, past Custom Tabs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GenUiWebappBrowserTest {
    private val activity = org.robolectric.Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun installBrowser(packageName: String) {
        fun resolving(intent: Intent) = shadowOf(activity.packageManager).addResolveInfoForIntent(
            intent,
            ResolveInfo().apply { activityInfo = ActivityInfo().apply { this.packageName = packageName; name = "$packageName.Main" } },
        )
        resolving(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE))
        resolving(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER))
    }

    @Test
    fun aSeparateWebappOpensInTheBrowserEvenWithCustomTabsEnabled() {
        installBrowser("test.browser")
        val url = "https://web.fixture.example/?profile=work#/genui-today"
        InAppBrowser(activity, dark = { false }, openWebLinksInBrowser = { false }).openInSystemBrowser(url)

        val started = shadowOf(activity).nextStartedActivity!!
        assertFalse(started.hasExtra(CustomTabsIntent.EXTRA_SESSION))
        assertEquals("test.browser", started.`package`)
        assertEquals(url, started.dataString)
    }

    @Test
    fun ordinaryLinksStillUseTheCustomTab() {
        installBrowser("test.browser")
        InAppBrowser(activity, dark = { false }, openWebLinksInBrowser = { false }).openUri("https://fixture.example/docs")

        val started = shadowOf(activity).nextStartedActivity!!
        assertTrue(started.hasExtra(CustomTabsIntent.EXTRA_SESSION))
    }
}
