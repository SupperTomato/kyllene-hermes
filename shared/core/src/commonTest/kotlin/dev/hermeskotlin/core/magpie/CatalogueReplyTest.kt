package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogueReplyTest {

    private val catalog = """
        {"schema":4,"fetched_at":"2026-12-10T12:00:00+00:00","errors":[],"total":5,"hermes_model":"acme/model-b",
         "cols":["id","name","owner","ctx","out","in","reasoning","levels","tools","voice","price"],
         "lists":[["text","image"],["low","medium","high"],["text"],[],["text","image","pdf","audio"]],
         "rows":[
           ["acme/model-b","Model B",null,200000,64000,0,1,1,1,null,[3.0,15.0,0.3,3.75]],
           ["acme/model-a","Model A",null,128000,16000,2,0,3,1,null,[0.15,0.6,null,null]],
           ["beta/model-c",null,"Beta Labs",1000000,null,4,1,3,0,null,[0,0,0,0]],
           ["gamma/model-d","Model D",null,32000,4096,2,0,3,0,null,null],
           ["acme-tts/voice-e","Voice E",null,null,null,2,0,3,0,"speech",[1.0,0,null,null]],
           "not a row",
           [null,"no id"]]}
    """.trimIndent()

    private val meta = """
        {"errors":[],"models":{"acme/model-a":{"calls":900,"across":true,"hermes":12,"tps":80.5,"ttft_ms":420,"n":300},
                               "acme/model-b":{"calls":50,"across":false,"tps":40},
                               "beta/model-c":{"calls":"7"}}}
    """.trimIndent()

    private val extra = """
        {"errors":[],"kinds":{"image":{"models":[{"id":"acme/draw-1","name":"Draw 1","provider_name":"Acme","off":false},
                                                  {"id":"beta/draw-1","name":"Draw 1","provider_name":"Beta","off":true}],
                                        "providers":2,"count":2,"distinct":1},
                              "embedding":{"models":[],"providers":0,"count":0,"distinct":0},
                              "speech":{"models":[{"id":"acme-tts/voice-e","name":"Voice E","provider_name":"Acme"}],"providers":1,"count":1,"distinct":1}}}
    """.trimIndent()

    private fun models() = MagpieApi.parseReply(catalog).decodeMagpie<CatalogueReply>().models()
    private fun meta() = MagpieApi.parseReply(meta).decodeMagpie<CatalogueMetaReply>()

    @Test
    fun readsRowsByTheirColumns() {
        val reply = MagpieApi.parseReply(catalog).decodeMagpie<CatalogueReply>()
        assertEquals("acme/model-b", reply.hermesModel)
        val models = reply.models()
        assertEquals(5, models.size)
        val b = models[0]
        assertEquals("Model B", b.name)
        assertEquals("acme", b.owner)
        assertEquals(200_000L, b.context)
        assertEquals(listOf("text", "image"), b.input)
        assertEquals(listOf("low", "medium", "high"), b.levels)
        assertTrue(b.reasoning && b.tools)
        assertEquals(15.0, b.priceOut)
        assertEquals(listOf(CatalogueCap.Vision, CatalogueCap.Tools, CatalogueCap.Reasoning), b.caps)
        val c = models[2]
        assertEquals("beta/model-c", c.name)
        assertEquals("Beta Labs", c.owner)
        assertNull(c.maxOutput)
        assertEquals(listOf(CatalogueCap.Vision, CatalogueCap.Reasoning, CatalogueCap.Pdf, CatalogueCap.Audio), c.caps)
        assertNull(models[3].price)
        assertEquals("speech", models[4].voice)
        assertNull(models[0].price(9))
    }

    @Test
    fun anEmptyReplyHasNoModels() {
        val reply = MagpieApi.parseReply("""{"errors":["model catalogue: timed out"],"rows":[]}""").decodeMagpie<CatalogueReply>()
        assertTrue(reply.models().isEmpty())
        assertTrue(Catalogue.usefulCaps(emptyList()).size == CatalogueCap.entries.size)
    }

    @Test
    fun filtersAndSorts() {
        val models = models()
        val meta = meta()
        assertEquals(
            listOf("beta/model-c", "Model A", "Model B", "Model D", "Voice E"),
            Catalogue.list(models, CatalogueFilter(), CatalogueSort.Name, meta).map { it.name },
        )
        assertEquals(
            listOf("acme/model-a", "acme/model-b", "beta/model-c"),
            Catalogue.list(models, CatalogueFilter(), CatalogueSort.Popular, meta).take(3).map { it.id },
        )
        assertEquals("beta/model-c", Catalogue.list(models, CatalogueFilter(), CatalogueSort.Context, meta).first().id)
        // Free sorts first, no price last.
        val cheapest = Catalogue.list(models, CatalogueFilter(), CatalogueSort.Input, meta).map { it.id }
        assertEquals("beta/model-c", cheapest.first())
        assertEquals("gamma/model-d", cheapest.last())
        assertEquals("acme/model-a", Catalogue.list(models, CatalogueFilter(), CatalogueSort.Speed, meta).first().id)

        assertEquals(listOf("acme/model-b", "beta/model-c"), Catalogue.list(models, CatalogueFilter(caps = setOf(CatalogueCap.Vision)), CatalogueSort.Name, meta).map { it.id }.sorted())
        assertEquals(listOf("beta/model-c"), Catalogue.list(models, CatalogueFilter(text = "beta labs"), CatalogueSort.Name, meta).map { it.id })
        assertEquals(2, Catalogue.list(models, CatalogueFilter(owner = "acme"), CatalogueSort.Name, meta).size)
        assertEquals(4, Catalogue.list(models, CatalogueFilter(pricedOnly = true), CatalogueSort.Name, meta).size)
        assertTrue(CatalogueFilter(pricedOnly = true).active && !CatalogueFilter().active)
    }

    @Test
    fun countsOwnersAndUsefulCaps() {
        val models = models()
        assertEquals(listOf("acme" to 2, "Beta Labs" to 1, "acme-tts" to 1, "gamma" to 1), Catalogue.owners(models))
        // Every cap some model lacks is worth a filter; one all models share isn't.
        assertEquals(CatalogueCap.entries, Catalogue.usefulCaps(models))
        val allTools = models.map { it.copy(tools = true) }
        assertTrue(CatalogueCap.Tools !in Catalogue.usefulCaps(allTools))
    }

    @Test
    fun readsUseAndExtras() {
        val meta = meta()
        assertEquals(900L, meta.of("acme/model-a").calls)
        assertEquals(true, meta.of("acme/model-a").across)
        assertEquals(420.0, meta.of("acme/model-a").ttftMs)
        assertEquals(7L, meta.of("beta/model-c").calls)
        assertEquals(0L, meta.of("unknown").calls)

        val extra = MagpieApi.parseReply(extra).decodeMagpie<CatalogueExtraReply>()
        assertEquals(2, extra.of(CatalogueKindId.Image).count)
        assertEquals("Beta", extra.of(CatalogueKindId.Image).models[1].providerName)
        assertTrue(extra.of(CatalogueKindId.Image).models[1].off)
        assertEquals(0, extra.of(CatalogueKindId.Video).count)
        assertEquals(2, extra.distinct)
    }

    @Test
    fun scalesPricesAndPicksTheBest() {
        assertEquals(0.0, Catalogue.priceFraction(null, 10.0))
        assertEquals(0.0, Catalogue.priceFraction(0.0, 10.0))
        assertEquals(1.0, Catalogue.priceFraction(10.0, 10.0), 1e-9)
        val cheap = Catalogue.priceFraction(0.1, 50.0)
        assertTrue(cheap > 0.1 && cheap < 0.3, "log scale keeps a cheap model visible: $cheap")
        assertEquals(0.15, Catalogue.best(listOf(3.0, 0.15, null), lowest = true))
        assertEquals(3.0, Catalogue.best(listOf(3.0, 0.15), lowest = false))
        assertNull(Catalogue.best(listOf(1.0, 1.0), lowest = true))
        assertNull(Catalogue.best(listOf(1.0, null), lowest = true))
        val max = Catalogue.maxPrices(models())
        assertEquals(3.0 to 15.0, max)
    }

    @Test
    fun comparesAtMostThree() {
        var compare = emptyList<String>()
        listOf("a", "b", "c", "d").forEach { compare = Catalogue.toggle(compare, it) }
        assertEquals(listOf("a", "b", "c"), compare)
        assertEquals(listOf("a", "c"), Catalogue.toggle(compare, "b"))
    }
}
