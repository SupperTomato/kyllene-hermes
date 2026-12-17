package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveReplyTest {

    private val at = overviewEpochMs("2026-12-16T18:00:00Z")!!

    private val sample = """
        {
          "schema": 4, "fetched_at": "2026-12-16T18:00:00Z", "errors": [], "configured": true,
          "filter": {"how": "Hermes's own key."},
          "hermes": {"count": 3, "inflight": [
            {"id": "i1", "phase": "thinking", "phase_text": "Sent to the model", "elapsed_ms": 170000, "model": "model-a", "provider_name": "Acme",
             "account": "sam…", "attempt": 2, "fallback": false, "ttft_ms": null, "agent": "hermes", "match": "chat", "chat": "c1", "speed": null},
            {"id": "i2", "phase": "answering", "elapsed_ms": 30000, "model": "model-b", "ttft_ms": 2500, "match": "chat", "chat": "c2",
             "speed": {"live": true, "rated": true, "now": 88.5, "avg": 70, "peak": 120, "output": 900, "curve": [10, null, 80]}},
            {"id": "i3", "phase": "mystery", "elapsed_ms": "5000", "match": "client"}
          ]},
          "others": {"count": 1, "inflight": [{"id": "o1", "phase": "tool", "elapsed_ms": 1000, "agent": "other-app", "match": ""}]},
          "gateway": {"inflight": 4, "waiting": 2, "tools": 1},
          "lanes": [{"provider_name": "Acme", "account": "sam…", "busy": 2, "waiting": 2, "limit": 4}],
          "limit": {"known": true, "limited": true, "key_name": "acme-key"},
          "hour": {"since": "2026-12-16T17:00:00Z", "hermes": {"calls": 40, "errors": 1, "retried": 2, "canceled": 1, "loops": 1, "handed_on": 1},
                   "gateway": {"calls": 90, "errors": 3, "retried": 4, "canceled": 2, "loops": 1}, "rows_read": 40, "complete": true},
          "recent": [
            {"id": "e1", "t": "2026-12-16T17:58:00Z", "kind": "error", "status": 502, "model": "model-a", "provider_name": "Acme", "tries": 2, "ms": 900, "text": "bad gateway"},
            {"id": "e2", "t": "2026-12-16T17:50:00Z", "kind": "error", "status": 502, "model": "model-a", "provider_name": "Acme", "tries": 1, "ms": 800, "text": "bad gateway"},
            {"id": "e3", "t": "2026-12-16T17:40:00Z", "kind": "canceled", "status": 499, "model": "model-b"}
          ],
          "loops": {"now": false, "window_min": 15, "chats": []},
          "chats": [{"chat": "c1", "title": "", "requests": 5, "in_flight": 1, "last": "2026-12-16T17:59:00Z", "state": "working", "looping": false, "avg_tps": null}],
          "samples": [[${at - 120_000}, 1, 3, 0], [${at - 119_000}, 2, 3, 0], [${at - 60_000}, 3, 5, 1]]
        }
    """.trimIndent()

    private fun decode(): LiveReply = MagpieApi.parseReply(sample).decodeMagpie()

    @Test
    fun decodesTheLiveReply() {
        val reply = decode()
        assertEquals(3, reply.hermes.count)
        val first = reply.hermes.inflight.first()
        assertEquals(2, first.attempt)
        assertNull(first.ttftMs)
        assertNull(first.speed)
        val speed = assertNotNull(reply.hermes.inflight[1].speed)
        assertEquals(listOf(10.0, null, 80.0), speed.curve)
        assertEquals(5000L, reply.hermes.inflight[2].elapsedMs, "a quoted number")
        assertEquals(2, reply.gateway.waiting)
        assertEquals(4, reply.lanes.single().limit)
        assertTrue(reply.limit.limited)
        assertEquals(1, reply.hour.hermes.handedOn)
        assertEquals(0, reply.hour.gateway.handedOn)
        assertEquals("working", reply.chats.single().state)
    }

    @Test
    fun aBareReplyIsIdle() {
        val reply = MagpieApi.parseReply("""{"configured": false, "errors": ["not configured"]}""").decodeMagpie<LiveReply>()
        assertEquals(false, reply.configured)
        assertEquals(0, reply.hermes.count)
        assertNull(reply.gateway.inflight)
        assertTrue(liveProblems(reply).isEmpty())
    }

    @Test
    fun problemsWorstFirst() {
        val reply = decode()
        val kinds = liveProblems(reply).map { it.kind }
        assertEquals(
            listOf(LiveProblemKind.Limit, LiveProblemKind.Queue, LiveProblemKind.Errors, LiveProblemKind.LoopsEarlier, LiveProblemKind.Retries, LiveProblemKind.Canceled),
            kinds,
            "170 s of thinking isn't slow yet",
        )
        val later = liveProblems(reply, driftMs = 60_000)
        assertTrue(LiveProblemKind.Slow in later.map { it.kind })
        assertEquals("model-a", liveSlowModel(reply, 60_000))
        assertEquals(3, liveProblems(reply).single { it.kind == LiveProblemKind.Retries }.count, "retried plus handed on")
        val looping = reply.copy(loops = LiveLoops(now = true, chats = listOf(LiveLoopChat(chat = "c9", loops = 2))))
        val first = liveProblems(looping).first()
        assertEquals(LiveProblemKind.Loop, first.kind)
        assertTrue(first.bad)
        assertFalse(LiveProblemKind.LoopsEarlier in liveProblems(looping).map { it.kind })
    }

    @Test
    fun groupsRepeatedFailures() {
        val groups = liveGroupEvents(decode().recent)
        assertEquals(2, groups.size)
        assertEquals(2, groups.first().times)
        assertEquals("e1", groups.first().event.id, "the newest of the group")
    }

    @Test
    fun phasesAndDrift() {
        val counts = livePhaseCounts(decode().hermes.inflight)
        assertEquals(listOf("thinking" to 1, "answering" to 1, "working" to 1), counts)
        assertEquals(0, liveDrift(null, at))
        assertEquals(5_000, liveDrift(at, at + 5_000))
        assertEquals(60_000, liveDrift(at, at + 600_000))
        assertEquals(0, liveDrift(at, at - 5_000))
    }

    @Test
    fun rollingReadings() {
        val reply = decode()
        val points = reply.rolling(at)
        assertEquals(3, points.size, "two readings within 1.5 s count once, the reply's own reading is added")
        assertEquals(at, points.last().at)
        assertEquals(3, points.last().hermes)
        val slots = liveRollingSlots(points, at, slots = 10)
        assertEquals(10, slots.size)
        assertEquals(3 to 5, slots.last())
        assertEquals(1 to 3, slots[8])
        assertNull(slots[0])
    }

    @Test
    fun keepsReadingsAcrossReplies() {
        val kept = listOf(LiveSample(at - 700_000, 1, 1, 0), LiveSample(at - 300_000, 2, 3, 0))
        val fresh = listOf(LiveSample(at - 299_500, 9, 9, 0), LiveSample(at, 3, 4, 1))
        val merged = liveMergeReadings(kept, fresh)
        assertEquals(listOf(at - 300_000, at), merged.map { it.at }, "older than ten minutes dropped, near-duplicates kept once")
        assertEquals(2, merged.first().hermes)
        assertTrue(liveMergeReadings(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun timelineScaleFitsTheLongest() {
        assertEquals(40_000, liveTimelineScale(0))
        assertEquals(60_000, liveTimelineScale(40_000))
        assertEquals(240_000, liveTimelineScale(200_000))
        assertEquals(7_200_000, liveTimelineScale(100_000_000))
    }

    @Test
    fun decodesHealth() {
        val health = MagpieApi.parseReply(
            """{"days": 7, "hermes": {"calls": 200, "errors": 2, "retried": 0, "canceled": 1, "loops": 0, "error_rate": 0.01,
                 "series": [{"label": "Dec 15", "calls": 100, "errors": 2}, {"label": "Dec 16", "calls": 100, "canceled": 1}]},
                 "gateway": null, "apps": [{"id": "x", "name": "Other app", "calls": 50, "loops": 3}]}""",
        ).decodeMagpie<LiveHealthReply>()
        val me = assertNotNull(health.hermes)
        assertNull(health.gateway)
        assertFalse(me.healthy)
        assertEquals(0.01, me.rate(LiveHealthKind.Errors))
        assertEquals(0.005, me.rate(LiveHealthKind.Canceled), "worked out when left out")
        assertEquals(listOf(2L, 1L), me.series.map { it.problems })
        assertTrue(LiveHealthBlock(calls = 10).healthy)
        assertNull(LiveHealthBlock().rate(LiveHealthKind.Loops))
        assertEquals(3, health.apps.single().loops)
    }
}
