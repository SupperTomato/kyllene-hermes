package dev.hermeskotlin.core.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Delivery directives written loosely, as smaller models do (ported from hermes-agent-clients' extractMessageMedia). */
class ReplyMediaTolerantTest {

    @Test
    fun aSpaceAfterTheColonIsFine() {
        val (text, media) = extractReplyMedia("Here is the report: MEDIA: /opt/data/out/report.pdf")
        assertEquals("Here is the report:", text)
        assertEquals(listOf("/opt/data/out/report.pdf"), media.map { it.source })
    }

    @Test
    fun aWordAfterASpaceIsProse() {
        val text = "Write MEDIA: and then the path."
        assertEquals(text to emptyList(), extractReplyMedia(text))
    }

    @Test
    fun quotedAndBracketedPathsMayHoldSpaces() {
        val (text, media) = extractReplyMedia(
            "First MEDIA:\"/opt/data/My Files/a.png\" then MEDIA: '/opt/data/b c.txt', and MEDIA:</opt/data/d e.pdf>.",
        )
        assertEquals("First then, and.", text)
        assertEquals(listOf("/opt/data/My Files/a.png", "/opt/data/b c.txt", "/opt/data/d e.pdf"), media.map { it.source })
        assertTrue(media[0].isImage)
        assertEquals("a.png", media[0].name)
    }

    @Test
    fun aWholeLinePathWithSpacesNeedsNoQuotes() {
        val (text, media) = extractReplyMedia("Done.\nMEDIA: /home/me/My Documents/report final.pdf\nBye.")
        assertEquals("Done.\n\nBye.", text)
        assertEquals(listOf("/home/me/My Documents/report final.pdf"), media.map { it.source })
    }

    @Test
    fun aPathFollowedByProseOnItsLineStaysAPathAndProse() {
        val (text, media) = extractReplyMedia("MEDIA:/opt/a.png and the notes.txt")
        assertEquals("and the notes.txt", text)
        assertEquals(listOf("/opt/a.png"), media.map { it.source })
    }

    @Test
    fun aListItemDirectiveTakesItsMarkerWithIt() {
        val (text, media) = extractReplyMedia("Files:\n- MEDIA:/opt/data/a.csv\n- MEDIA: \"/opt/data/b c.csv\"\n1. MEDIA:/opt/data/c.csv\nDone.")
        assertEquals("Files:\n\nDone.", text)
        assertEquals(listOf("/opt/data/a.csv", "/opt/data/b c.csv", "/opt/data/c.csv"), media.map { it.source })
    }

    @Test
    fun aQuotedDirectiveKeepsTheQuote() {
        val (text, media) = extractReplyMedia("> Result:\n> MEDIA: /opt/data/a.png\n> End")
        assertEquals("> Result:\n>\n> End", text)
        assertEquals(listOf("/opt/data/a.png"), media.map { it.source })
    }

    @Test
    fun aPathBrokenAfterASlashIsJoined() {
        val (text, media) = extractReplyMedia("Saved:\nMEDIA:/opt/data/very/long/folder/\nquarterly-report.xlsx\nThanks.")
        assertEquals("Saved:\n\nThanks.", text)
        assertEquals(listOf("/opt/data/very/long/folder/quarterly-report.xlsx"), media.map { it.source })
    }

    @Test
    fun aPathOnTheLineAfterABareDirectiveIsTaken() {
        val (text, media) = extractReplyMedia("MEDIA:\n- </opt/data/chart.png>")
        assertEquals("", text)
        assertEquals(listOf("/opt/data/chart.png"), media.map { it.source })
        assertTrue(media.single().isImage)
    }

    @Test
    fun aNextLineThatIsntAFileNameIsNotJoined() {
        val (text, media) = extractReplyMedia("MEDIA:/opt/data/folder/\nThat folder holds everything.")
        assertEquals("That folder holds everything.", text)
        assertEquals(listOf("/opt/data/folder/"), media.map { it.source })
    }

    @Test
    fun emphasisAroundTheDirectiveGoesWithIt() {
        val (text, media) = extractReplyMedia("Your file: **MEDIA:/opt/data/a.pdf**\n_MEDIA:/opt/data/b.pdf_")
        assertEquals("Your file:", text)
        assertEquals(listOf("/opt/data/a.pdf", "/opt/data/b.pdf"), media.map { it.source })
    }

    @Test
    fun aSandboxSchemeIsDropped() {
        val (_, media) = extractReplyMedia("MEDIA: sandbox:/workspace/out.png")
        assertEquals(listOf("/workspace/out.png"), media.map { it.source })
    }

    @Test
    fun loosePathsInCodeStaySamples() {
        val reply = "```\nMEDIA: /opt/data/a b.png\nMEDIA:/opt/data/dir/\nx.png\n```\nInline `MEDIA: \"/opt/c d.png\"` too."
        assertEquals(reply to emptyList(), extractReplyMedia(reply))
    }

    @Test
    fun aContinuationInCodeIsNotJoined() {
        val (text, media) = extractReplyMedia("MEDIA:/opt/data/dir/\n`x.png`")
        assertEquals("`x.png`", text)
        assertEquals(listOf("/opt/data/dir/"), media.map { it.source })
    }

    @Test
    fun imagesStillKeepTheirOrderWithLooseDirectives() {
        val (_, media) = extractReplyMedia("MEDIA: \"/tmp/b b.png\"\n![a](/tmp/a.png)\n- MEDIA:/tmp/c/\nc.png")
        assertEquals(listOf("/tmp/b b.png", "/tmp/a.png", "/tmp/c/c.png"), media.map { it.source })
    }
}
