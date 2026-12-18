package dev.hermeskotlin.android.phonetools4

import android.app.Application
import android.text.Spanned
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phonetools4.AgentBoard
import dev.hermeskotlin.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Round 4, phonetools4 [R4-1-18]: the Hermes board widget draws the kept lines as plain text, and none when it mustn't. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AgentBoardWidgetTest {
    private val context = RuntimeEnvironment.getApplication()
    private val on = AppSettings(phoneTools = true, phoneToolsOn = listOf(PhoneTool.Board.id))
    private val board = AgentBoard("Today", listOf("Gym 7:00", "Read https://fixture.example/plan"), updatedAtMillis = 1_800_000_000_000L)

    private fun draw(board: AgentBoard, settings: AppSettings?): View =
        AgentBoardWidgets.views(context, board, settings).apply(context, FrameLayout(context))

    private fun View.text(id: Int) = findViewById<TextView>(id)

    @Test
    fun theLinesShowAsPlainTextWithNoLinks() {
        val view = draw(board, on)
        assertEquals("Today", view.text(R.id.ptl4_board_title).text.toString())
        assertEquals("Gym 7:00", view.text(R.id.ptl4_board_row1).text.toString())
        val link = view.text(R.id.ptl4_board_row2)
        assertEquals("Read https://fixture.example/plan", link.text.toString())
        // Nothing turns it into a link: no auto-link and no spans.
        assertEquals(0, link.autoLinkMask)
        assertFalse(link.text is Spanned && (link.text as Spanned).getSpans(0, link.text.length, Any::class.java).isNotEmpty())
        assertEquals(View.GONE, view.findViewById<View>(R.id.ptl4_board_row3).visibility)
        assertTrue(view.text(R.id.ptl4_board_footer).text.isNotEmpty())
    }

    @Test
    fun withAppLockOnTheLinesStayHidden() {
        val view = draw(board, on.copy(appLock = true))
        assertEquals(View.GONE, view.findViewById<View>(R.id.ptl4_board_row1).visibility)
        assertEquals(context.getString(R.string.ptl4_board_title_default), view.text(R.id.ptl4_board_title).text.toString())
        assertEquals(context.getString(R.string.ptl4_board_locked), view.text(R.id.ptl4_board_footer).text.toString())
    }

    @Test
    fun withTheToolOffItSaysWhereToTurnItOn() {
        val view = draw(board, AppSettings())
        assertEquals(View.GONE, view.findViewById<View>(R.id.ptl4_board_row1).visibility)
        assertEquals(context.getString(R.string.ptl4_board_off), view.text(R.id.ptl4_board_footer).text.toString())
    }

    @Test
    fun anEmptyBoardSaysSo() {
        val view = draw(AgentBoard(), on)
        assertEquals(context.getString(R.string.ptl4_board_empty), view.text(R.id.ptl4_board_footer).text.toString())
    }
}
