package dev.hermeskotlin.android.widget

import android.app.Application
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import dev.hermeskotlin.android.HeraldActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CoverWidgetTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun aFlipsCoverScreenIsDisplayOne() {
        assertEquals(SAMSUNG_COVER_DISPLAY, coverDisplayOf(listOf(0 to true, 1 to true)))
    }

    @Test
    fun aPhoneWithOneScreenOpensWhereItIs() {
        assertNull(coverDisplayOf(listOf(0 to true)))
        assertNull(coverDisplayOf(emptyList()))
    }

    @Test
    fun aCastOrPresentationScreenIsNoCoverScreen() {
        assertNull(coverDisplayOf(listOf(0 to true, 1 to false)))
        assertNull(coverDisplayOf(listOf(0 to true, 2 to true)))
    }

    @Test
    fun eachButtonHasItsOwnLink() {
        assertEquals(listOf("hermes://voice-chat", "hermes://new-chat-voice", "hermes://new-chat"), CoverWidget.ACTIONS.map { it.second })
    }

    @Test
    fun aTapOpensTheAppOnItsLink() {
        val drawn: View = CoverWidget.views(context).apply(context, FrameLayout(context))
        CoverWidget.ACTIONS.forEach { (id, link) ->
            drawn.findViewById<View>(id).performClick()
            val started = shadowOf(context).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, started.action)
            assertEquals(link, started.dataString)
            assertEquals(HeraldActivity::class.java.name, started.component?.className)
        }
    }
}
