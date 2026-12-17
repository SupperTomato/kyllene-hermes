package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelsReplyTest {

    private val sample = """
        {"schema":4,"fetched_at":"2026-12-16T10:00:00+00:00","errors":[],"days":30,
         "models":[
          {"model":"model-a","name":"Model A","calls":90,"errors":3,"canceled":1,"tokens":50000,"cost":2.5,"cache_hit":0.7,
           "ttft_ms":1100,"tps":55,"error_rate":0.0333,"cost_per_1k":27.7,"sample":40,"ttft_p50":900,"ttft_p90":2100,
           "ms_p50":4000,"ms_p90":9000,"tps_p50":60,"tps_p90":90,
           "efforts":[{"id":"high","n":20},{"id":"low","n":5}],
           "providers":[{"id":"acme","name":"Acme","calls":80,"errors":2,"ttft_ms":1000,"tps":58}],
           "gateway":[{"provider":"acme","variant":"fast","ttft_ms":800,"tps":70,"n":300}],
           "trend":[0,30,60],
           "recent_errors":[{"t":"2026-12-16T09:00:00+00:00","status":429,"type":"rate_limit","provider":"acme","text":"slow down"}]},
          {"model":"model-b","name":"","calls":10,"errors":0,"tokens":9000,"cost":0.9,"cache_hit":null,"ttft_ms":400,"tps":null,
           "cost_per_1k":90.0,"sample":5,"trend":[10,0,0]},
          {"model":"model-c","name":"Model C","calls":2,"tokens":100,"cost":0,"sample":1,"ttft_ms":300}
         ],
         "more":4,"sample":{"rows":100,"of":250},"labels":["Dec 14","Dec 15","Dec 16"]}
    """.trimIndent()

    private fun reply() = MagpieApi.parseReply(sample).decodeMagpie<ModelsReply>()

    @Test
    fun decodesTheReply() {
        val r = reply()
        assertEquals(3, r.models.size)
        assertEquals(4, r.more)
        assertEquals(250, r.sample.of)
        assertEquals(102, r.totalCalls)
        assertEquals(3, r.totalErrors)
        val a = r.models[0]
        assertEquals(900.0, a.firstToken)
        assertTrue(a.firstTokenIsMedian)
        assertEquals(60.0, a.speed)
        assertEquals("429", a.recentErrors[0].status)
        assertEquals("Acme", a.providers[0].label)
        assertEquals("fast", a.gateway[0].variant)
        assertEquals(2, a.activeDays)
        assertEquals("model-b", r.models[1].label)
        assertEquals(400.0, r.models[1].firstToken)
        assertNull(r.models[1].speed)
        assertEquals(0.0, r.models[2].failRate)
    }

    @Test
    fun highlightsNeedEnoughTimedRequests() {
        val h = modelsHighlights(reply().models)
        assertEquals("model-a", h.mostUsed?.model)
        // model-c is quickest but has one timed request.
        assertEquals("model-b", h.fastestStart?.model)
        assertEquals("model-a", h.fastestOutput?.model)
        assertEquals("model-a", h.cheapest?.model)
        assertEquals("model-a", h.mostFailed?.model)
    }

    @Test
    fun sortsWithUnknownsLast() {
        val models = reply().models
        assertEquals(listOf("model-a", "model-b", "model-c"), modelsSorted(models, ModelsSort.Requests, false).map { it.model })
        assertEquals(listOf("model-c", "model-b", "model-a"), modelsSorted(models, ModelsSort.FirstToken, true).map { it.model })
        assertEquals(listOf("model-a", "model-b", "model-c"), modelsSorted(models, ModelsSort.PerThousand, true).map { it.model })
        assertEquals(listOf("model-a", "model-b", "model-c"), modelsSorted(models, ModelsSort.Speed, false).map { it.model })
        assertEquals(listOf("model-a", "model-c", "model-b"), modelsSorted(models, ModelsSort.Name, true).map { it.model })
        assertTrue(ModelsSort.Name.ascendingFirst)
    }

    @Test
    fun mixFoldsTheTail() {
        val (top, restCount, restValue) = modelsMix(reply().models, ModelsMixMetric.Cost, top = 1)
        assertEquals(listOf("model-a"), top.map { it.model })
        assertEquals(2, restCount)
        assertEquals(0.9, restValue)
    }

    @Test
    fun toleratesAnEmptyReply() {
        val r = MagpieApi.parseReply("""{"errors":["models: timed out"],"models":null}""").decodeMagpie<ModelsReply>()
        assertTrue(r.models.isEmpty())
        assertNull(modelsHighlights(r.models).mostUsed)
    }
}
