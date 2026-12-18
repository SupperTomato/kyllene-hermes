package dev.hermeskotlin.ui.shell

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.SidebarPage
import dev.hermeskotlin.ui.home.LunaGreeting
import dev.hermeskotlin.ui.home.lunaGreetingFor
import dev.hermeskotlin.ui.home.lunaGreetingParts
import dev.hermeskotlin.ui.sessions.lunaShownDestination
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The menu's pages: their order, Edit this menu's moves and hiding, and every old sidebar page still reachable. */
class LunaDestinationsTest {

    @Test
    fun theMenuComesInItsGroupsWithSettingsLast() {
        val shown = lunaMenuShown(AppSettings())
        assertEquals(LunaDestination.entries.toList(), shown)
        assertEquals(LunaDestination.Settings, shown.last())
        assertEquals(
            listOf(LunaDestination.Today, LunaDestination.Chats, LunaDestination.BotsRooms, LunaDestination.Inbox, LunaDestination.Scheduled),
            shown.filter { it.group == LunaMenuGroup.Main },
        )
    }

    @Test
    fun everyOldSidebarPageIsStillSomewhere() {
        for (page in SidebarPage.entries) {
            // Archived is Home's chip now; everything else is a page of the menu.
            if (page == SidebarPage.Archived) continue
            assertNotNull(LunaDestination.of(page), "$page has no place on the menu")
        }
        assertEquals(LunaDestination.InsightsUsage, LunaDestination.of(SidebarPage.SubscriptionUsage))
        assertEquals(LunaDestination.SkillsTools, LunaDestination.of(SidebarPage.Capabilities))
    }

    @Test
    fun movingAPageStaysInsideItsGroup() {
        val down = lunaMenuMoved(emptyList(), LunaDestination.Today, up = false)
        assertEquals(listOf(LunaDestination.Chats, LunaDestination.Today), lunaMenuOrder(down).take(2))
        // The last of the main places can't move into Hermes's group, nor the first of Hermes's out of it.
        val stuck = lunaMenuMoved(emptyList(), LunaDestination.Scheduled, up = false)
        assertEquals(lunaMenuOrder(emptyList()), lunaMenuOrder(stuck))
        val stuckUp = lunaMenuMoved(emptyList(), LunaDestination.SkillsTools, up = true)
        assertEquals(lunaMenuOrder(emptyList()), lunaMenuOrder(stuckUp))
        val magpieUp = lunaMenuMoved(emptyList(), LunaDestination.Magpie, up = true)
        val hermes = lunaMenuOrder(magpieUp).filter { it.group == LunaMenuGroup.Hermes }
        assertEquals(LunaDestination.Magpie, hermes[hermes.size - 2])
    }

    @Test
    fun anOrderFromAnOlderVersionKeepsNewPagesInTheirGroup() {
        val order = listOf("Magpie", "Config", "NoLongerAPage")
        val all = lunaMenuOrder(order)
        assertEquals(LunaDestination.entries.size, all.size)
        val hermes = all.filter { it.group == LunaMenuGroup.Hermes }
        assertEquals(listOf(LunaDestination.Magpie, LunaDestination.Config), hermes.take(2))
    }

    @Test
    fun hidingAndShowingAPage() {
        val hidden = AppSettings().withLunaMenuShown(LunaDestination.Magpie, shown = false)
        assertFalse(LunaDestination.Magpie in lunaMenuShown(hidden))
        val back = hidden.withLunaMenuShown(LunaDestination.Magpie, shown = true)
        assertTrue(LunaDestination.Magpie in lunaMenuShown(back))
    }

    @Test
    fun settingsCantBeHidden() {
        val tried = AppSettings().withLunaMenuShown(LunaDestination.Settings, shown = false)
        assertTrue(LunaDestination.Settings in lunaMenuShown(tried))
        assertFalse(lunaMenuHides(LunaDestination.Settings, listOf("Settings"), emptyList()))
    }

    @Test
    fun pagesHiddenInTheOldSidebarPagesStayHiddenAndShowingOneShowsThemAgain() {
        val old = AppSettings(sidebarNavHidden = listOf(SidebarPage.Insights.name, SidebarPage.SubscriptionUsage.name, SidebarPage.Config.name))
        val shown = lunaMenuShown(old)
        assertFalse(LunaDestination.InsightsUsage in shown)
        assertFalse(LunaDestination.Config in shown)
        // Only one of its two pages hidden: still there.
        val half = AppSettings(sidebarNavHidden = listOf(SidebarPage.Insights.name))
        assertTrue(LunaDestination.InsightsUsage in lunaMenuShown(half))
        val again = old.withLunaMenuShown(LunaDestination.InsightsUsage, shown = true)
        assertTrue(LunaDestination.InsightsUsage in lunaMenuShown(again))
        assertEquals(listOf(SidebarPage.Config.name), again.sidebarNavHidden)
    }

    @Test
    fun resetPutsEverythingBack() {
        val edited = AppSettings(lunaMenuOrder = listOf("Magpie"), lunaMenuHidden = listOf("Plugins"), sidebarNavHidden = listOf(SidebarPage.Config.name))
        val reset = edited.withLunaMenuReset()
        assertEquals(LunaDestination.entries.toList(), lunaMenuShown(reset))
    }

    @Test
    fun aDeviceThatCantOpenAPageLeavesItOut() {
        val shown = lunaMenuShown(AppSettings()) { it != LunaDestination.Inbox }
        assertFalse(LunaDestination.Inbox in shown)
    }

    @Test
    fun theWideSidebarMarksTheOpenPage() {
        assertEquals(LunaDestination.InsightsUsage, lunaShownDestination("subscription-usage", bots = false))
        assertEquals(LunaDestination.SkillsTools, lunaShownDestination("capabilities", bots = false))
        assertEquals(LunaDestination.Inbox, lunaShownDestination("inbox", bots = false))
        assertEquals(null, lunaShownDestination("files:1", bots = false))
        assertEquals(LunaDestination.BotsRooms, lunaShownDestination(null, bots = true))
        assertEquals(LunaDestination.Chats, lunaShownDestination(null, bots = false))
    }

    @Test
    fun theGreetingFollowsTheHour() {
        assertEquals(LunaGreeting.Night, lunaGreetingFor(3))
        assertEquals(LunaGreeting.Morning, lunaGreetingFor(5))
        assertEquals(LunaGreeting.Morning, lunaGreetingFor(11))
        assertEquals(LunaGreeting.Afternoon, lunaGreetingFor(12))
        assertEquals(LunaGreeting.Evening, lunaGreetingFor(18))
        assertEquals(LunaGreeting.Evening, lunaGreetingFor(22))
        assertEquals(LunaGreeting.Night, lunaGreetingFor(23))
    }

    @Test
    fun theGreetingsGoldWordIsMarked() {
        assertEquals(Triple("Good ", "evening", ""), lunaGreetingParts("Good *evening*"))
        assertEquals(Triple("", "晚上", "好"), lunaGreetingParts("*晚上*好"))
        assertEquals(Triple("Hello", "", ""), lunaGreetingParts("Hello"))
    }

    @Test
    fun theListDocksWhereTheChatKeepsAPhonesWidth() {
        assertFalse(lunaListDocks(360.dpOf(), 800.dpOf(), 0.dpOf(), 304.dpOf()))
        assertTrue(lunaListDocks(1280.dpOf(), 800.dpOf(), 0.dpOf(), 304.dpOf()))
        // An unfolded book-style phone: tall enough, and the chat keeps 360dp beside the list.
        assertTrue(lunaListDocks(700.dpOf(), 840.dpOf(), 0.dpOf(), 304.dpOf()))
        // A phone on its side: too short to keep a list open.
        assertFalse(lunaListDocks(800.dpOf(), 360.dpOf(), 0.dpOf(), 304.dpOf()))
    }

    private fun Int.dpOf() = androidx.compose.ui.unit.Dp(toFloat())
}
