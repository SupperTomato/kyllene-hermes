package dev.hermeskotlin.ui.browser4

import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.browser4.BrowserDockSettings
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.FoldHinge
import dev.hermeskotlin.ui.WindowFit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Browser4PolicyTest {

    private fun tool(id: String, name: String, running: Boolean = false, earlier: Boolean = false) = ToolActivity(id = id, name = name, running = running, earlier = earlier)

    private fun turn(running: Boolean, vararg messages: ChatMessage) = ChatState(running = running, messages = messages.toList())

    @Test
    fun browserToolsAreToldFromOtherTools() {
        for (name in listOf("browser", "browser_navigate", "browser_cdp", "browser_handoff", "browser.click", "mcp__playwright__browser_click", "BROWSER_TYPE")) {
            assertTrue(browser4IsBrowserTool(name), name)
        }
        for (name in listOf("web_search", "web_extract", "terminal", "computer_use", "browserless", "my_browser_tool")) {
            assertFalse(browser4IsBrowserTool(name), name)
        }
    }

    @Test
    fun onlyTheCurrentRunningTurnCounts() {
        // A browser tool earlier in the turn still counts between its calls.
        val browsing = turn(
            true,
            ChatMessage.User("p", "Find flights"),
            ChatMessage.Assistant("r", tools = listOf(tool("t1", "browser_navigate"))),
        )
        assertEquals(Browser4Activity("p", running = true, browsing = true), browser4Activity(browsing))
        // The last turn browsed; this one runs the terminal.
        val newer = turn(
            true,
            ChatMessage.User("old", "Flights"),
            ChatMessage.Assistant("old-reply", tools = listOf(tool("t1", "browser_navigate"))),
            ChatMessage.User("new", "Explain this word"),
            ChatMessage.Assistant("new-reply", tools = listOf(tool("t2", "terminal", running = true))),
        )
        assertEquals(Browser4Activity("new", running = true, browsing = false), browser4Activity(newer))
        // A queued prompt doesn't end the browsing turn ahead of it.
        val queued = turn(
            true,
            ChatMessage.User("active", "Flights"),
            ChatMessage.Assistant("reply", tools = listOf(tool("t1", "mcp__playwright__browser_click", running = true))),
            ChatMessage.User("queued", "And hotels", queued = true),
        )
        assertEquals("active", browser4Activity(queued).turnKey)
        assertTrue(browser4Activity(queued).browsing)
        // A finished turn isn't browsing, and tools from an earlier, collapsed part aren't either.
        assertFalse(browser4Activity(browsing.copy(running = false)).browsing)
        val collapsed = turn(true, ChatMessage.User("p", "x"), ChatMessage.Assistant("r", tools = listOf(tool("t1", "browser_click", earlier = true))))
        assertFalse(browser4Activity(collapsed).browsing)
    }

    @Test
    fun hermesBrowsingOpensThePaneForTheTurnAndAFinishedLaterTurnClosesIt() {
        val browsing = Browser4Activity("a", running = true, browsing = true)
        val opened = Browser4Open().after(browsing, auto = true)
        assertTrue(opened.open)
        assertFalse(opened.byUser)
        // Between tool calls and while the turn runs on, it stays.
        assertTrue(opened.after(Browser4Activity("a", running = true, browsing = false), auto = true).open)
        assertTrue(opened.after(Browser4Activity("a", running = false, browsing = false), auto = true).open)
        // A new turn that hasn't browsed yet doesn't make it jump.
        assertTrue(opened.after(Browser4Activity("b", running = true, browsing = false), auto = true).open)
        // That turn ended without the browser: it goes.
        assertFalse(opened.after(Browser4Activity("b", running = false, browsing = false), auto = true).open)
        // Off in Settings: it never opens by itself.
        assertFalse(Browser4Open().after(browsing, auto = false).open)
    }

    @Test
    fun theGlobeOpensUntilClosedAndAClosedPaneWaitsForTheNextTurn() {
        val idle = Browser4Activity("a", running = false, browsing = false)
        val byUser = Browser4Open().openedByUser()
        assertTrue(byUser.after(Browser4Activity("z", running = false, browsing = false), auto = true).open)
        val browsing = Browser4Activity("a", running = true, browsing = true)
        val closed = Browser4Open().after(browsing, auto = true).closed(browsing)
        assertFalse(closed.open)
        assertFalse(closed.after(browsing, auto = true).open)
        assertTrue(closed.after(Browser4Activity("b", running = true, browsing = true), auto = true).open)
        assertNull(byUser.closed(idle).turn)
    }

    @Test
    fun thePaneGoesWhereTheWindowHasRoom() {
        val book = FoldHinge(halfOpened = false, horizontal = false, left = 880f, top = 0f, right = 880f, bottom = 2000f)
        val tableTop = FoldHinge(halfOpened = true, horizontal = true, left = 0f, top = 1300f, right = 1080f, bottom = 1300f)
        assertEquals(Browser4Layout.Side, browser4Layout(1200.dp, WindowFit.Wide, null, desktop = true))
        assertEquals(Browser4Layout.Side, browser4Layout(880.dp, WindowFit.Wide, book, desktop = false))
        assertEquals(Browser4Layout.Sheet, browser4Layout(600.dp, WindowFit.Phone, null, desktop = true))
        assertEquals(Browser4Layout.Sheet, browser4Layout(412.dp, WindowFit.Phone, null, desktop = false))
        assertEquals(Browser4Layout.TableTop, browser4Layout(412.dp, WindowFit.Phone, tableTop, desktop = false))
        assertEquals(Browser4Layout.Bar, browser4Layout(340.dp, WindowFit.Cover, null, desktop = false))
        // Wide enough but a phone in landscape: still a sheet.
        assertEquals(Browser4Layout.Sheet, browser4Layout(780.dp, WindowFit.Phone, null, desktop = false))
    }

    @Test
    fun theDockedPaneLeavesTheChatItsRoom() {
        assertEquals(528.dp, browser4SideWidth(1200.dp, null, null))
        assertEquals(840.dp, browser4SideWidth(1200.dp, 2000.dp, null))
        assertEquals(300.dp, browser4SideWidth(1200.dp, 100.dp, null))
        // A book fold: the right page.
        assertEquals(500.dp, browser4SideWidth(1000.dp, 300.dp, 500.dp))
        val limits = browser4SideLimits(720.dp)
        assertTrue(limits.endInclusive <= 360.dp)
        assertTrue(browser4SheetHeight(760.dp) in 220.dp..456.dp)
    }

    @Test
    fun opensByItselfByDefaultAndKeepsThisDevicesWidth() {
        assertEquals(BrowserDockSettings(autoOpen = true, paneWidthDp = null), AppSettings().browserDock)
    }
}
