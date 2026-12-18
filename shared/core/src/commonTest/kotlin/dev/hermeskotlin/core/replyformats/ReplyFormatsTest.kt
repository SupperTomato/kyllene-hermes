package dev.hermeskotlin.core.replyformats

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplyFormatsTest {
    private val key = ReplyFormats.key("https://gateway.fixture.example", "work")

    @Test
    fun theBuiltInSamplesDraw() {
        for (spec in ReplyFormats.BUILT_IN) assertNotNull(ReplyFormats.card(spec, spec.sample), spec.id)
        val transit = assertIs<ReplyFormatCard.Tickets>(ReplyFormats.card(ReplyFormats.BUILT_IN[0], ReplyFormats.BUILT_IN[0].sample))
        assertEquals(3, transit.legs.size)
        assertEquals("walk", transit.legs[0].mode)
        assertEquals(listOf("Park", "Market"), transit.legs[1].stops.map { it.name })
        assertEquals("08:40", transit.legs[2].stops.single().time)
        val flights = assertIs<ReplyFormatCard.Compare>(ReplyFormats.card(ReplyFormats.BUILT_IN[1], ReplyFormats.BUILT_IN[1].sample))
        assertEquals("Flight", flights.columns.first().label)
        assertEquals(3, flights.rows.size)
        assertTrue(flights.markdownTable().startsWith("| Flight | Departs |"))
    }

    @Test
    fun aBlockNamesItsFormat() {
        assertEquals("transit", ReplyFormats.formatOf("luna-format", """{"format":"transit","legs":[]}"""))
        assertEquals("transit", ReplyFormats.formatOf("LUNA-FORMAT", """ {"format":"Transit"} """))
        assertNull(ReplyFormats.formatOf("json", """{"format":"transit"}"""))
        assertNull(ReplyFormats.formatOf("luna-format", """{"format":"no spaces allowed"}"""))
        assertNull(ReplyFormats.formatOf("luna-format", "not json"))
    }

    @Test
    fun dataThatDoesntFitStaysCode() {
        val transit = ReplyFormats.BUILT_IN[0]
        assertNull(ReplyFormats.card(transit, """{"format":"transit","legs":[]}"""))
        assertNull(ReplyFormats.card(transit, """{"format":"transit","legs":[{"mode":"bus"}]}"""), "a leg needs where it goes")
        assertNull(ReplyFormats.card(transit, "[1,2]"))
        val flights = ReplyFormats.BUILT_IN[1]
        assertNull(ReplyFormats.card(flights, """{"items":[{"other":"x"}]}"""), "nothing in any of its columns")
    }

    @Test
    fun aComparisonsCellsAreSafeInATable() {
        val spec = ReplyFormatSpec("plans", "Plans", ReplyFormatLayout.Compare, fields = listOf(ReplyFormatField("name", "Name"), ReplyFormatField("note", "Note")))
        val card = assertIs<ReplyFormatCard.Compare>(ReplyFormats.card(spec, """{"items":[{"name":"A|B","note":"line\nbreak"},{"name":"C"}]}"""))
        val table = card.markdownTable()
        assertTrue("A\\|B" in table, table)
        assertTrue("line break" in table)
        assertTrue("| C | — |" in table, "an empty cell shows a dash")
    }

    @Test
    fun aComparisonWithoutFieldsTakesItsItemsKeys() {
        val spec = ReplyFormatSpec("x", "X", ReplyFormatLayout.Compare)
        val card = assertIs<ReplyFormatCard.Compare>(ReplyFormats.card(spec, """{"items":[{"name":"a","cost":3},{"name":"b","when":"now"}]}"""))
        assertEquals(listOf("name", "cost", "when"), card.columns.map { it.key })
        assertEquals(listOf("b", "", "now"), card.rows[1])
    }

    @Test
    fun aFieldsCardKeepsTheFormatsOrderAndLabels() {
        val spec = ReplyFormatSpec("order", "Order", ReplyFormatLayout.Fields, fields = listOf(ReplyFormatField("status", "Status"), ReplyFormatField("eta", "Arrives")))
        val card = assertIs<ReplyFormatCard.Fields>(ReplyFormats.card(spec, """{"format":"order","title":"Parcel","eta":"Fri","status":"Shipped","extra":"x"}"""))
        assertEquals(listOf("Status" to "Shipped", "Arrives" to "Fri"), card.rows)
        assertEquals("Parcel", card.title)
    }

    @Test
    fun aDraftIsCheckedAndItsSampleMustDraw() {
        val draft = ReplyFormats.parseDraft(
            """{"id":"Bike Rides","name":"Bike rides","layout":"tickets","description":"Rides by bike share","fields":[{"key":"bikes","label":"Bikes free"}],
               "sample":{"title":"To work","legs":[{"mode":"bike","from":"Dock A","to":"Dock B","depart":"08:00","arrive":"08:20","bikes":"4"}]}}""",
        )
        assertNotNull(draft)
        assertEquals("bike-rides", draft.id)
        assertEquals(ReplyFormatLayout.Tickets, draft.layout)
        val sample = Json.parseToJsonElement(draft.sample) as JsonObject
        assertEquals("bike-rides", sample["format"]!!.jsonPrimitive.content, "the sample names its format")
        val card = assertIs<ReplyFormatCard.Tickets>(ReplyFormats.card(draft, draft.sample))
        assertEquals(listOf("Bikes free" to "4"), card.legs.single().extras)

        assertNull(ReplyFormats.parseDraft("""{"id":"x","layout":"spiral"}"""), "an unknown layout")
        assertNull(ReplyFormats.parseDraft("""{"id":"","layout":"fields"}"""), "no id")
        assertNull(ReplyFormats.parseDraft("""{"id":"x","layout":"tickets","sample":{"legs":[]}}"""), "a sample that doesn't draw")
        assertNull(ReplyFormats.parseDraft("nonsense"))
    }

    @Test
    fun formatsAreKeptPerGatewayAndProfile() {
        val mine = ReplyFormatSpec("trips", "Trips", ReplyFormatLayout.Tickets, key = key)
        val elsewhere = mine.copy(key = ReplyFormats.key("https://gateway.fixture.example", null), name = "Other trips")
        val formats = listOf(mine, elsewhere)
        assertEquals(listOf("trips", "transit", "flights"), ReplyFormats.available(formats, emptyList(), key).map { it.id })
        assertEquals("Trips", ReplyFormats.available(formats, emptyList(), key).first().name)
        assertEquals(listOf("trips"), ReplyFormats.available(formats, listOf("transit", "flights"), key).map { it.id })
        assertEquals(listOf("transit", "flights"), ReplyFormats.available(listOf(mine.copy(enabled = false)), emptyList(), key).map { it.id })
        assertEquals("https://gateway.fixture.example" to "work", ReplyFormats.splitKey(key))
        assertEquals("https://gateway.fixture.example" to null, ReplyFormats.splitKey(ReplyFormats.key("https://gateway.fixture.example", null)))
    }

    @Test
    fun aUserFormatReplacesABuiltInOfTheSameId() {
        val own = ReplyFormatSpec("transit", "My transit", ReplyFormatLayout.Tickets, key = key)
        val list = ReplyFormats.available(listOf(own), emptyList(), key)
        assertEquals(listOf("My transit", "Flight comparison"), list.map { it.name })
    }

    @Test
    fun approvingReplacesTheSameIdAndKeepsAtMostFortyPerProfile() {
        val one = ReplyFormatSpec("a", "A", ReplyFormatLayout.Fields, key = key)
        val updated = ReplyFormats.approve(listOf(one), one.copy(name = "A2"))
        assertEquals(listOf("A2"), updated.map { it.name })
        val many = (0 until ReplyFormats.MAX_FORMATS).map { one.copy(id = "f$it") }
        val after = ReplyFormats.approve(many, one.copy(id = "new"))
        assertEquals(ReplyFormats.MAX_FORMATS, after.size)
        assertEquals("f1", after.first().id, "the oldest made room")
        assertEquals("new", after.last().id)
    }

    @Test
    fun thePluginHearsOnlyEnabledFormats() {
        val on = ReplyFormatSpec("a", "A", ReplyFormatLayout.Fields, description = "d", fields = listOf(ReplyFormatField("k", "K")), key = key)
        val payload = Json.parseToJsonElement(ReplyFormats.pluginPayload(listOf(on, on.copy(id = "b", enabled = false)))).jsonObject
        val formats = payload["formats"]!!.jsonArray
        assertEquals(1, formats.size)
        assertEquals("fields", formats[0].jsonObject["layout"]!!.jsonPrimitive.content)
        assertEquals("K", formats[0].jsonObject["fields"]!!.jsonArray[0].jsonObject["label"]!!.jsonPrimitive.content)
    }

    @Test
    fun theDraftPromptCarriesTheWishAndAShortenedReply() {
        val prompt = ReplyFormats.draftPrompt("x".repeat(5_000), "trains as tickets")
        assertTrue("trains as tickets" in prompt)
        assertTrue("```luna-format-draft" in prompt)
        assertTrue(prompt.length < 4_500, "the reply is cut to 2,000 characters")
    }
}
