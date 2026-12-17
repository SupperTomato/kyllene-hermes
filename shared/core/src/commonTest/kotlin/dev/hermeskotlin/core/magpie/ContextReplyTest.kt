package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContextReplyTest {

    private val sample = """
        {"schema":4,"fetched_at":"2026-12-16T10:00:00+00:00","errors":[],"days":7,
         "agents":[
          {"agent":"scripts","requests":300,"sessions":4,"errors":1,"median":12000,"p90":40000,"baseline":3000,"window":200000,
           "cache":0.81,"growth":900,"peak_fill":0.62,"compacts":2,"mcp":0,"score":88,
           "shares":{"system":0.1,"tools":0.2,"chat":0.69,"upstream":0.01},
           "scores":[{"key":"cache","points":30,"most":30},{"key":"lean","points":20,"most":25}],
           "tags":[{"key":"cache-friendly","tone":"good","value":0.81},{"key":"steady","tone":"good","value":0}],
           "models":["model-a"],"clients":[],"latest":"2026-12-16T09:00:00+00:00"},
          {"agent":"acme-cli","requests":20,"sessions":2,"score":45,"shares":{}}
         ],
         "sessions":[
          {"id":"s-1","agent":"scripts","model":"group/model-a","first":"2026-12-15T08:00:00+00:00","last":"2026-12-16T09:00:00.123456789-08:00",
           "requests":30,"peak":120000,"window":200000,"fill":0.6,"latest":110000,"compacts":1,"growth":1500,"cache":0.8,
           "parts":[["system",3000],["chat",90000],["results",17000],["bad"]],
           "points":[[1797382134,5000],[1797382166,9000],[1797382279,120000]],
           "hermes":{"chat":"chat-1","title":"A chat"}},
          {"id":"s-2","agent":"acme-cli","model":"model-b","last":"2026-12-16T10:00:00+00:00","requests":3,"peak":5000,
           "window":0,"fill":null,"latest":5000,"growth":4000,"cache":null,"parts":[],"points":[],"hermes":null},
          {"id":"s-3","agent":"acme-cli","model":"model-b","last":"2026-12-14T10:00:00Z","requests":8,"peak":9000,
           "growth":100,"hermes":null}
         ],
         "total_sessions":12,"hermes":{"agent":"scripts","sessions":1,"chats":1}}
    """.trimIndent()

    private fun reply() = MagpieApi.parseReply(sample).decodeMagpie<ContextReply>()

    @Test
    fun decodesTheReply() {
        val r = reply()
        assertEquals(2, r.agents.size)
        assertEquals(12, r.totalSessions)
        assertEquals("scripts", r.hermesAgent?.agent)
        assertEquals(listOf("s-1"), r.mine.map { it.id })
        val a = r.agents[0]
        assertEquals(0.62, a.peakFill)
        assertEquals(0.69, a.shares["chat"])
        assertEquals("cache-friendly", a.tags[0].key)
        val s = r.sessions[0]
        assertEquals("model-a", s.modelLabel)
        assertEquals(listOf("system" to 3000.0, "chat" to 90000.0, "results" to 17000.0), s.partList)
        assertEquals(listOf(5000.0, 9000.0, 120000.0), s.curve)
        assertEquals("A chat", s.hermes?.title)
        assertNull(r.sessions[1].fill)
        assertNull(r.agents[1].cache)
    }

    @Test
    fun filtersAndSortsSessions() {
        val all = reply().sessions
        assertEquals(listOf("s-1", "s-3", "s-2"), contextSessions(all, ContextWho.All, ContextSort.Biggest).map { it.id })
        assertEquals(listOf("s-2", "s-1", "s-3"), contextSessions(all, ContextWho.All, ContextSort.Growing).map { it.id })
        // s-1 ended 2026-12-16 17:00 UTC, after s-2.
        assertEquals(listOf("s-1", "s-2", "s-3"), contextSessions(all, ContextWho.All, ContextSort.Latest).map { it.id })
        assertEquals(listOf("s-1"), contextSessions(all, ContextWho.Hermes, ContextSort.Biggest).map { it.id })
        assertEquals(listOf("s-3", "s-2"), contextSessions(all, ContextWho.Others, ContextSort.Biggest).map { it.id })
    }

    @Test
    fun partsFoldSlivers() {
        val parts = contextParts(listOf("chat" to 0.69, "tools" to 0.2, "system" to 0.1, "upstream" to 0.01, "files" to 0.0))
        assertEquals(listOf("chat", "tools", "system", CONTEXT_OTHER), parts.map { it.first })
        assertEquals(0.01, parts.last().second)
        assertTrue(contextParts(emptyList()).isEmpty())
    }

    @Test
    fun gradesAndMineSummary() {
        assertEquals(ContextGrade.Excellent, contextGrade(88))
        assertEquals(ContextGrade.Good, contextGrade(70))
        assertEquals(ContextGrade.Fair, contextGrade(50))
        assertEquals(ContextGrade.NeedsCare, contextGrade(49))
        val mine = contextMine(reply().mine)
        assertEquals("s-1", mine.biggest?.id)
        assertEquals(1500.0, mine.growth)
        assertEquals(1, mine.compacts)
        assertEquals(0.8, mine.cache)
        assertNull(contextMine(emptyList()).biggest)
    }

    @Test
    fun toleratesAnErrorReply() {
        val r = MagpieApi.parseReply("""{"errors":["context: timed out"],"days":7,"agents":[],"sessions":[]}""").decodeMagpie<ContextReply>()
        assertTrue(r.agents.isEmpty())
        assertNull(r.hermesAgent)
        assertTrue(r.mine.isEmpty())
    }
}
