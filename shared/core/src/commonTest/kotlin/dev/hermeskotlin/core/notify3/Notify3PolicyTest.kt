package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.mutedChatKey
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(kotlin.time.ExperimentalTime::class)
class Notify3PolicyTest {
    private val night = 23 * 60
    private val day = 12 * 60

    @Test
    fun defaultsTellEverythingAsBefore() {
        val prefs = AppSettings()
        for (kind in listOf(Notify3Kind.Reply, Notify3Kind.Request, Notify3Kind.Bot, Notify3Kind.Room, Notify3Kind.Automation, Notify3Kind.Test)) {
            assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs, kind, night, postedToday = 500), kind.name)
        }
    }

    @Test
    fun newCategoriesStartOffAndAutomationsOn() {
        val prefs = AppSettings()
        assertEquals(Notify3Verdict.Drop, Notify3Policy.decide(prefs, Notify3Kind.System, day))
        assertEquals(Notify3Verdict.Drop, Notify3Policy.decide(prefs, Notify3Kind.Subagent, day))
        assertEquals(Notify3Verdict.Drop, Notify3Policy.decide(prefs, Notify3Kind.Kanban, day))
        assertEquals(Notify3Verdict.Drop, Notify3Policy.decide(prefs, Notify3Kind.Queued, day))
        assertEquals(Notify3Verdict.Drop, Notify3Policy.decide(prefs.copy(notifyAutomations = false), Notify3Kind.Automation, day))
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs.copy(notifySubagents = true), Notify3Kind.Subagent, day))
    }

    @Test
    fun silentQuietHoursSilenceEverythingApprovalsIncludedOnlyInTheWindow() {
        val prefs = AppSettings(notifyQuietMode = Notify3QuietMode.Silent)
        assertEquals(Notify3Verdict.Silent, Notify3Policy.decide(prefs, Notify3Kind.Reply, night))
        assertEquals(Notify3Verdict.Silent, Notify3Policy.decide(prefs, Notify3Kind.Request, night))
        // 06:59 is still in 22:00–07:00, 07:00 isn't.
        assertEquals(Notify3Verdict.Silent, Notify3Policy.decide(prefs, Notify3Kind.Bot, 6 * 60 + 59))
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs, Notify3Kind.Bot, 7 * 60))
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs, Notify3Kind.Request, day))
        // What the user asked for always shows as it is.
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs, Notify3Kind.Test, night))
    }

    @Test
    fun aDigestHoldsAllButRequestsWhichBreakThrough() {
        val prefs = AppSettings(notifyQuietMode = Notify3QuietMode.Digest)
        assertEquals(Notify3Verdict.Hold, Notify3Policy.decide(prefs, Notify3Kind.Reply, night))
        assertEquals(Notify3Verdict.Hold, Notify3Policy.decide(prefs, Notify3Kind.Automation, night))
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs, Notify3Kind.Request, night))
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs, Notify3Kind.Reply, day))
        // A muted category isn't held for later either.
        assertEquals(Notify3Verdict.Drop, Notify3Policy.decide(prefs, Notify3Kind.Kanban, night))
    }

    @Test
    fun theDailyCapSilencesTheRestButNotRequests() {
        val prefs = AppSettings(notifyDailyCap = 10)
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs, Notify3Kind.Reply, day, postedToday = 9))
        assertEquals(Notify3Verdict.Silent, Notify3Policy.decide(prefs, Notify3Kind.Reply, day, postedToday = 10))
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(prefs, Notify3Kind.Request, day, postedToday = 99))
    }

    @Test
    fun quietHoursEndAndTheDigestIsDue() {
        val digest = AppSettings(notifyQuietMode = Notify3QuietMode.Digest)
        assertEquals(8 * 60, Notify3Policy.minutesUntilQuietEnds(digest, 23 * 60))
        assertEquals(1, Notify3Policy.minutesUntilQuietEnds(digest, 6 * 60 + 59))
        assertNull(Notify3Policy.minutesUntilQuietEnds(digest, day))
        assertNull(Notify3Policy.minutesUntilQuietEnds(AppSettings(), night))
        assertFalse(Notify3Policy.digestDue(digest, night))
        assertTrue(Notify3Policy.digestDue(digest, day))
        // Turned off at night: what was held goes out now.
        assertTrue(Notify3Policy.digestDue(AppSettings(), night))
    }

    @Test
    fun aTimedMuteEndsAnHourLaterOrTheNextMorningAtEight() {
        val now = 1_800_000_000_000L
        assertEquals(now + 3_600_000L, notify3MuteEnds(Notify3MuteFor.Hour, now, 10 * 60))
        assertNull(notify3MuteEnds(Notify3MuteFor.Always, now, 10 * 60))
        val start = now - now % 60_000L
        // 22:30: 9 h 30 min to 8:00 tomorrow; 06:00: 2 h to 8:00 today; 08:00 itself: tomorrow's.
        assertEquals(start + (9 * 60 + 30) * 60_000L, notify3MuteEnds(Notify3MuteFor.UntilMorning, now, 22 * 60 + 30))
        assertEquals(start + 2 * 60 * 60_000L, notify3MuteEnds(Notify3MuteFor.UntilMorning, now, 6 * 60))
        assertEquals(start + 24 * 60 * 60_000L, notify3MuteEnds(Notify3MuteFor.UntilMorning, now, 8 * 60))
    }

    @Test
    fun aTimedMuteLastsUntilItsEndAndUnmutingClearsBothKinds() {
        val gw = "https://gateway.test"
        val key = mutedChatKey(gw, null, "s1")
        var prefs = AppSettings().withChatMutedUntil(gw, null, "s1", until = 2_000, nowMillis = 1_000)
        assertEquals(2_000L, prefs.timedMuteEnds(key, 1_500))
        assertTrue(prefs.isChatMutedForNow(gw, null, "s1", 1_999))
        assertFalse(prefs.isChatMutedForNow(gw, null, "s1", 2_000))
        assertFalse(key in prefs.mutedChats)

        // For good replaces the timed one; a mute that ran out is forgotten on the next change.
        prefs = prefs.copy(mutedChatsUntil = prefs.mutedChatsUntil + ("old" to 10L))
            .withChatMutedUntil(gw, null, "s1", until = null, nowMillis = 1_000)
        assertTrue(key in prefs.mutedChats)
        assertEquals(emptyMap(), prefs.mutedChatsUntil)

        prefs = prefs.withChatUnmuted(gw, null, "s1")
        assertFalse(key in prefs.mutedChats)
        assertNull(prefs.timedMuteEnds(key, 0))
    }

    @Test
    fun aCronPatternDecidesWhetherARunNotifies() {
        val prefs = AppSettings().withCronPattern("default", "uptime", "down|error")
        assertTrue(prefs.cronRunNotifies("default", "uptime", "Site is DOWN since 4:00"))
        assertFalse(prefs.cronRunNotifies("default", "uptime", "All green"))
        // Other jobs, and a job without one, notify every run.
        assertTrue(prefs.cronRunNotifies("default", "prices", "anything"))
        assertTrue(prefs.cronRunNotifies("work", "uptime", "All green"))
        // Not a regular expression: looked for as text.
        val plain = AppSettings().withCronPattern("default", "p", "price (")
        assertTrue(plain.cronRunNotifies("default", "p", "the price (USD) fell"))
        assertFalse(plain.cronRunNotifies("default", "p", "nothing new"))
        assertFalse(notify3PatternValid("price ("))
        // Blank clears it.
        assertEquals(emptyMap(), prefs.withCronPattern("default", "uptime", "  ").cronNotifyPatterns)
    }

    @Test
    fun theDigestKeepsOneLinePerChatAndTakesThemOnce() = runTest {
        val digest = Notify3Digest(InMemoryKeyValueStore())
        digest.hold(Notify3Held("Reply", "Chat A", "first", at = 1, chat = "a"))
        digest.hold(Notify3Held("Reply", "Chat A", "second", at = 2, chat = "a"))
        digest.hold(Notify3Held("Automation", "Prices", "BTC up\nmore", at = 3))
        assertEquals(2, digest.held().size)
        assertEquals(listOf("Prices: BTC up", "Chat A: second"), Notify3Digest.lines(digest.held()))
        assertEquals(2, digest.take().size)
        assertEquals(emptyList(), digest.take())
        repeat(Notify3Digest.MAX_HELD + 5) { digest.hold(Notify3Held("Automation", "Job", "$it", at = it.toLong())) }
        assertEquals(Notify3Digest.MAX_HELD, digest.held().size)
    }

    @Test
    fun theDailyCountStartsOverEachDay() {
        val count = Notify3DailyCount()
        count.told(100)
        count.told(100)
        assertEquals(2, count.today(100))
        assertEquals(0, count.today(101))
        count.told(101)
        assertEquals(1, count.today(101))
    }

    @Test
    fun aJobPastItsNextRunByFiveMinutesIsOverdue() {
        val now = 1_800_000_000_000L
        fun at(ms: Long) = kotlin.time.Instant.fromEpochMilliseconds(ms).toString()
        val late = CronJob(id = "a", nextRunAt = at(now - 6 * 60_000L))
        assertTrue(late.notify3Overdue(now))
        assertEquals(6, late.notify3OverdueMinutes(now))
        assertFalse(CronJob(id = "b", nextRunAt = at(now - 4 * 60_000L)).notify3Overdue(now))
        assertFalse(CronJob(id = "c", nextRunAt = at(now + 60_000L)).notify3Overdue(now))
        assertFalse(late.copy(state = "paused").notify3Overdue(now))
        assertFalse(late.copy(enabled = false).notify3Overdue(now))
        assertFalse(CronJob(id = "d").notify3Overdue(now))
    }
}
