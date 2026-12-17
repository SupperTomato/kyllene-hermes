package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrivacyReplyTest {

    private val summary = """
        {"schema":1,"fetched_at":"2026-12-16T10:00:00+00:00","errors":[],"since":"2026-11-01","hermes_client":"OpenAI",
         "setup":{"secrets":true,"personal":true,"model":{"on":true,"name":"model-a","auto":true,"device":"gpu"},
                  "words":3,"allow":1,"rules":0,"actions":[{"kind":"Api key","action":"block"}],"route_to":"","unmasked":[],
                  "images":{"on":true,"reader":"reader-a","strict":false}},
         "dashboard_url":"https://magpie.example.test",
         "totals":{"n":420,"distinct":42,"requests":120,"put_back":300,"not_put_back":100,"blocked":0},
         "series":[{"day":"2026-12-15","requests":60,"n":200,"distinct":20},{"day":"2026-12-16","requests":60,"n":220,"distinct":22}],
         "hours":[0,0,0,0,0,0,0,0,10,20,30,40,50,60,70,80,60,0,0,0,0,0,0,0],
         "kinds":[{"name":"PERSON","label":"Person","n":200,"distinct":20,"secret":false},
                  {"name":"API_KEY","label":"API key","n":120,"distinct":2,"secret":true},
                  {"name":"EMAIL","label":"E-mail","n":50,"distinct":10,"secret":false},
                  {"name":"PHONE","label":"Phone","n":20,"distinct":5,"secret":false},
                  {"name":"IBAN","label":"IBAN","n":15,"distinct":2,"secret":true},
                  {"name":"MAC","label":"MAC","n":10,"distinct":1,"secret":false},
                  {"name":"SSN","label":"SSN","n":3,"distinct":1,"secret":true},
                  {"name":"SERIAL","label":"Serial","n":2,"distinct":1,"secret":false}],
         "clients":[{"name":"OpenAI","n":300,"hermes":true},{"name":"app-b","n":120,"hermes":false}],
         "providers":[{"name":"provider-a","n":400},{"name":"provider-b","n":20}],
         "checked":[{"name":"OpenAI","looked":100,"masked":40,"rules":2,"hermes":true}],
         "by":{"known":20,"model":12,"rule":10}}
    """.trimIndent()

    private val moreJson = """
        {"schema":1,"fetched_at":"2026-12-16T10:00:00+00:00","errors":[],"covered_days":7,
         "grid":[{"day":"2026-12-15","hours":[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24],"known":true},
                 {"day":"2026-12-16","hours":[5,0,0,0,0,0,0,0,0,0,9,0,0,0,0,0,0,0,0,0,0,0,0,7],"known":true},
                 {"day":"2026-12-09","hours":[],"known":false}],
         "previous":{"n":350,"not_put_back":80,"kinds":{"PERSON":150},"agents":{"OpenAI":200},"days_covered":5},
         "apps":[{"name":"OpenAI","n":300,"before":200,"series":[1,2,3,4,5,6,7],"looked":100,"masked":40,"rules":2,"hermes":true},
                 {"name":"app-b","n":120,"before":null,"series":[],"looked":0,"masked":0,"rules":0,"hermes":false}],
         "peak":{"day":"2026-12-15","hour":23,"n":24}}
    """.trimIndent()

    private val reply = MagpieApi.parseReply(summary).decodeMagpie<PrivacyReply>()
    private val more = MagpieApi.parseReply(moreJson).decodeMagpie<PrivacyMore>()

    @Test
    fun decodesTheSummary() {
        assertEquals(420L, reply.totals?.n)
        assertEquals(0.75, reply.totals!!.putBackShare!!, 1e-9)
        assertEquals("OpenAI", reply.hermesName)
        assertEquals("OpenAI", reply.hermes?.name)
        assertEquals(24, reply.hours.size)
        assertEquals(42L, reply.by.total)
        assertEquals("block", reply.setup?.actions?.single()?.action)
        assertFalse(reply.setup!!.off)
        assertTrue(PrivacySetup().off)
    }

    @Test
    fun aFailedSummaryHasNoTotals() {
        val failed = MagpieApi.parseReply("""{"errors":["privacy: timed out"],"totals":null}""").decodeMagpie<PrivacyReply>()
        assertNull(failed.totals)
        assertEquals("OpenAI", failed.hermesName, "the name Hermes shows up as, when the reply doesn't say")
    }

    @Test
    fun decodesTheGridAndThePeriodBefore() {
        assertEquals(3, more.grid?.size)
        assertEquals(200L, more.previous?.agents?.get("OpenAI"))
        assertNull(more.apps[1].before)
        assertEquals(0.4, more.apps[0].maskedShare!!, 1e-9)
        assertNull(more.apps[1].maskedShare)
        assertEquals(23, more.peak?.hour)
        val failed = MagpieApi.parseReply("""{"errors":["x"],"grid":null}""").decodeMagpie<PrivacyMore>()
        assertNull(failed.grid)
    }

    @Test
    fun cellsHideUnknownDaysAndTodaysLaterHours() {
        val cells = more.cells(hourNow = 10)
        assertEquals(24, cells[0].size)
        assertEquals(24L, cells[0][23], "a past day keeps every hour")
        assertTrue(cells[2].all { it == null }, "a day before records is unknown, not zero")
        // The last row is today: hours after now aren't known yet.
        val todayFirst = PrivacyMore(grid = listOf(more.grid!![0], more.grid!![1])).cells(hourNow = 10)
        assertEquals(9L, todayFirst[1][10])
        assertNull(todayFirst[1][11])
        assertEquals(0L, todayFirst[1][1])
        assertEquals(7L, PrivacyMore(grid = listOf(more.grid!![1])).cells(hourNow = null)[0][23])
    }

    @Test
    fun trendsComparePerDayRates() {
        val trend = privacyTrendOf(more, 7)!!
        assertFalse(trend.full, "5 of 7 days had records before")
        // 420 over 7 days against 350 over 5: 60 against 70 a day.
        assertEquals(60.0 / 70.0 - 1, trend.change(420, 350)!!, 1e-9)
        assertNull(trend.change(10, 0))
        assertNull(trend.change(10, null))
        assertTrue(trend.small(20, 30))
        assertFalse(trend.small(420, 350))
        assertNull(privacyTrendOf(null, 7))
        assertNull(privacyTrendOf(more.copy(previous = null), 7))
    }

    @Test
    fun kindsKeepTheTopSevenAndGatherTheRest() {
        val slices = privacyKindSlices(reply.kinds)
        assertEquals(8, slices.size)
        assertEquals("Person", slices[0].label)
        assertTrue(slices[1].secret)
        assertTrue(slices.last().rest)
        assertEquals(2L, slices.last().n)
        assertEquals(7, privacyKindSlices(reply.kinds.take(7)).size)
        assertTrue(privacyKindSlices(emptyList()).isEmpty())
    }

    @Test
    fun readsDays() {
        val d = privacyDate("2026-12-16")!!
        assertEquals(2026, d.year)
        assertEquals(12, d.month)
        assertEquals(16, d.day)
        assertEquals(3, d.weekday, "a Wednesday")
        assertEquals(4, privacyDate("1970-01-01")!!.weekday, "a Thursday")
        assertEquals(1, privacyDate("2024-02-26T00:00:00")!!.weekday, "a Monday")
        assertNull(privacyDate("soon"))
        assertNull(privacyDate("2026-13-01"))
    }
}
