package dev.hermeskotlin.android.proactive

import android.app.Application
import android.app.Notification
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.proactive.ProactiveBriefJob
import dev.hermeskotlin.core.proactive.ProactivePanel
import dev.hermeskotlin.core.proactive.ProactiveWidgetRow
import dev.hermeskotlin.core.proactive.ProactiveWidgetSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ProactiveAndroidTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun theBridgeComesFirstInTheHead() {
        val html = "<!doctype html><html><head><title>t</title></head><body><script>x()</script></body></html>"
        val shimmed = MiniAppActivity.withShim(html)
        assertTrue(shimmed.indexOf("KylleneBridge") in 0 until shimmed.indexOf("<title>"))
        assertTrue(shimmed.startsWith("<!doctype html><html><head><script>"))
    }

    @Test
    fun aPageWithoutAHeadStillGetsTheBridgeFirst() {
        assertTrue(MiniAppActivity.withShim("<html><body>hi</body></html>").startsWith("<html><script>"))
        assertTrue(MiniAppActivity.withShim("<p>hi</p>").startsWith("<script>"))
    }

    @Test
    fun theBridgeOffersOnlyItsFourCalls() {
        val shim = MiniAppActivity.SHIM
        listOf("ask:", "speak:", "toast:", "vibrate:").forEach { assertTrue(it, it in shim) }
        assertTrue("Object.freeze(api)" in shim)
    }

    @Test
    fun aCheckInsOrTheBriefsRunIsItsOwnCategory() {
        fun titled(title: String): Notification = NotificationCompat.Builder(context, "x").setContentTitle(title).build()
        assertEquals(Notify3Kind.CheckIn, ProactiveNotify.kindOf(titled("Kyllene: check-in (morning)")))
        assertEquals(Notify3Kind.CheckIn, ProactiveNotify.kindOf(titled(ProactiveBriefJob.NAME)))
        assertNull(ProactiveNotify.kindOf(titled("Nightly backup")))
        assertNull(ProactiveNotify.kindOf(NotificationCompat.Builder(context, "x").build()))
    }

    @Test
    fun theBriefWidgetShowsTheHeadlineAndItsRows() {
        val snapshot = ProactiveWidgetSnapshot(
            headline = "Two things need you",
            rows = listOf(ProactiveWidgetRow("Pay the invoice", "Overdue", warn = true), ProactiveWidgetRow("Dentist", "16:00")),
        )
        val view = ProactiveWidgets.brief(context, snapshot).apply(context, FrameLayout(context))
        assertEquals("Two things need you", view.findViewById<TextView>(R.id.proactive_brief_headline).text.toString())
        assertEquals("Pay the invoice  ·  Overdue", view.findViewById<TextView>(R.id.proactive_brief_row1).text.toString())
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.proactive_brief_row2).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.proactive_brief_row3).visibility)
    }

    @Test
    fun anEmptyWidgetSaysWhereToSetItUp() {
        val brief = ProactiveWidgets.brief(context, null).apply(context, FrameLayout(context))
        assertEquals(context.getString(R.string.proactive_widget_brief_empty), brief.findViewById<TextView>(R.id.proactive_brief_headline).text.toString())
        val panel = ProactiveWidgets.panel(context, null).apply(context, FrameLayout(context))
        assertEquals(context.getString(R.string.proactive_widget_panel_empty), panel.findViewById<TextView>(R.id.proactive_panel_title).text.toString())
    }

    @Test
    fun thePanelWidgetShowsThePinnedPanel() {
        val panel = ProactivePanel("spend", "Spend today", "stat", subtitle = "OpenRouter", value = "4.20", unit = "USD", updatedAt = System.currentTimeMillis())
        val view = ProactiveWidgets.panel(context, ProactiveWidgetSnapshot(panel = panel)).apply(context, FrameLayout(context))
        assertEquals("Spend today", view.findViewById<TextView>(R.id.proactive_panel_title).text.toString())
        assertEquals(panel.glance, view.findViewById<TextView>(R.id.proactive_panel_value).text.toString())
        assertEquals("OpenRouter", view.findViewById<TextView>(R.id.proactive_panel_footer).text.toString())
    }
}
