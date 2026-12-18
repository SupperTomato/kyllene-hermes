package dev.hermeskotlin.core.replycards

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EvidenceCardsTest {

    @Test
    fun aSourceCardFromJson() {
        val card = EvidenceCards.parse(
            "source-card",
            """{"title":"Tides explained","url":"https://www.fixture.example/tides","publisher":"Fixture Times","date":"2026-03-04","quote":"The moon pulls the sea.","note":"Primary explainer"}""",
        )
        val sources = assertIs<EvidenceCard.Sources>(card).sources
        val s = sources.single()
        assertEquals("Tides explained", s.title)
        assertEquals("https://www.fixture.example/tides", s.url)
        assertEquals("fixture.example", s.host)
        assertEquals("Fixture Times", s.publisher)
        assertEquals("2026-03-04", s.date)
        assertEquals("The moon pulls the sea.", s.quote)
        assertEquals("Primary explainer", s.note)
    }

    @Test
    fun severalSourcesAsAnArrayOrUnderSources() {
        val array = EvidenceCards.parse("citation", """[{"title":"A","url":"https://a.fixture.example"},{"title":"B"}]""")
        assertEquals(listOf("A", "B"), assertIs<EvidenceCard.Sources>(array).sources.map { it.title })
        val wrapped = EvidenceCards.parse("source-card", """{"sources":[{"name":"C","link":"https://c.fixture.example/x"}]}""")
        assertEquals("https://c.fixture.example/x", assertIs<EvidenceCard.Sources>(wrapped).sources.single().url)
    }

    @Test
    fun sourcesWrittenAsLinesWithAQuoteThatEndsAtTheNote() {
        val card = EvidenceCards.parse(
            "source-card",
            """
            title: Harbour report
            url: https://fixture.example/harbour?id=3
            site: Port Desk
            date: 12 May 2026
            quote: Ships wait longer
            in the winter.
            note: Shows the delay
            ---
            title: Second
            """.trimIndent(),
        )
        val sources = assertIs<EvidenceCard.Sources>(card).sources
        assertEquals(2, sources.size)
        assertEquals("https://fixture.example/harbour?id=3", sources[0].url)
        assertEquals("Port Desk", sources[0].publisher)
        assertEquals("Ships wait longer\nin the winter.", sources[0].quote)
        assertEquals("Shows the delay", sources[0].note)
        assertEquals("Second", sources[1].title)
    }

    @Test
    fun onlyWebAddressesAreKept() {
        val card = EvidenceCards.parse("source-card", """{"title":"Odd","url":"javascript:alert(1)"}""")
        assertNull(assertIs<EvidenceCard.Sources>(card).sources.single().url)
        assertNull(EvidenceCards.parse("source-card", """{"url":"file:///etc/passwd"}"""), "no title and no web address: stays code")
        assertNull(EvidenceCards.webUrl("https://"))
        assertNull(EvidenceCards.webUrl("https://fixture.example/a b"))
    }

    @Test
    fun aWhatsAppQuoteFromLinesKeepsColonsInItsText() {
        val card = EvidenceCards.parse(
            "quote-whatsapp",
            """
            from: Sam Fixture
            chat: Climbing club
            time: Tue 18:42
            text: Meet at 7: bring ropes.
            Second line: still the message.
            """.trimIndent(),
        )
        val q = assertIs<EvidenceCard.Quote>(card)
        assertEquals(EvidenceCard.Kind.WhatsApp, q.kind)
        assertEquals("Sam Fixture", q.sender)
        assertEquals("Climbing club", q.place)
        assertEquals("Tue 18:42", q.time)
        assertEquals("Meet at 7: bring ropes.\nSecond line: still the message.", q.text)
    }

    @Test
    fun discordEmailAndFileQuotes() {
        val discord = assertIs<EvidenceCard.Quote>(EvidenceCards.parse("quote-discord", """{"author":"mod","channel":"#general","timestamp":"2026-01-02 10:00","message":"Server restarts at noon"}"""))
        assertEquals("#general", discord.place)
        assertEquals(EvidenceCard.Kind.Discord, discord.kind)
        val email = assertIs<EvidenceCard.Quote>(EvidenceCards.parse("quote-email", "From: billing@fixture.example\nSubject: Your invoice\nDate: 3 Feb\n\nThe invoice is attached."))
        assertEquals("Your invoice", email.subject)
        assertEquals("The invoice is attached.", email.text)
        val file = assertIs<EvidenceCard.Quote>(EvidenceCards.parse("quote-file", "path: src/app/Main.kt\nlines: 12-14\ntext:\n    fun main() {\n        run()\n    }"))
        assertEquals("src/app/Main.kt", file.place)
        assertEquals("12-14", file.lines)
        assertTrue(file.text.contains("    fun main() {"), "a file quote keeps its indentation")
    }

    @Test
    fun freeTextIsTheMessage() {
        val q = assertIs<EvidenceCard.Quote>(EvidenceCards.parse("quote-sms", "Running late, ten minutes"))
        assertEquals("Running late, ten minutes", q.text)
        assertEquals("", q.sender)
    }

    @Test
    fun whatCantBeReadStaysCode() {
        assertNull(EvidenceCards.parse("quote-whatsapp", "from: someone\nchat: x"), "no text")
        assertNull(EvidenceCards.parse("quote-discord", "{not json"))
        assertNull(EvidenceCards.parse("source-card", "   "))
        assertNull(EvidenceCards.parse("quote-unknown", "text: hi"))
        assertNull(EvidenceCards.parse(null, "text: hi"))
        assertNull(EvidenceCards.parse("source-card", "x".repeat(EvidenceCards.MAX_SOURCE + 1)))
    }

    @Test
    fun aHugeOddBlockDoesNotThrow() {
        val odd = buildString { repeat(3000) { append("note:\n\n---\n:") } }
        EvidenceCards.parse("source-card", odd.take(EvidenceCards.MAX_SOURCE))
        EvidenceCards.parse("quote-message", "[".repeat(10_000))
    }
}
