package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.replycards.ReplyVideoLinks.Site
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplyVideoLinksTest {
    @Test
    fun youTubeVimeoAndFiles() {
        val found = ReplyVideoLinks.find(
            "Watch https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1m30s, then https://youtu.be/abcdefghijk?t=90 and " +
                "[this](https://vimeo.com/123456) or https://example.com/clip.mp4.\n```\nhttps://youtu.be/zzzzzzzzzzz\n```",
        )
        assertEquals(listOf(Site.YouTube, Site.YouTube, Site.Vimeo), found.map { it.site })
        assertEquals(90, found[0].startSeconds)
        assertEquals("dQw4w9WgXcQ", found[0].id)
        assertTrue(found[0].embedUrl.startsWith("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        assertTrue("start=90" in found[0].embedUrl)
    }

    @Test
    fun theFourthAndRepeatsAreLeftOut() {
        val reply = "https://youtu.be/aaaaaaaaaaa https://youtu.be/aaaaaaaaaaa https://example.com/a.webm https://example.com/b.mov https://example.com/c.mp4"
        assertEquals(ReplyVideoLinks.MAX, ReplyVideoLinks.find(reply).size)
        assertEquals(1, ReplyVideoLinks.find(reply).count { it.site == Site.YouTube })
    }

    @Test
    fun notVideos() {
        assertNull(ReplyVideoLinks.parse("https://youtube.com/channel/abc"))
        assertNull(ReplyVideoLinks.parse("https://youtu.be/short"))
        assertNull(ReplyVideoLinks.parse("https://example.com/page"))
    }

    @Test
    fun startTimes() {
        assertEquals(90, ReplyVideoLinks.startSeconds("90"))
        assertEquals(3723, ReplyVideoLinks.startSeconds("1h2m3s"))
        assertEquals(90, ReplyVideoLinks.startSeconds("01:30"))
        assertEquals(0, ReplyVideoLinks.startSeconds("soon"))
        assertEquals("1:02:03", ReplyVideoLinks.clock(3723))
    }

    @Test
    fun playerPageEscapes() {
        val page = ReplyVideoLinks.playerPage(ReplyVideoLinks.Video("https://e.com/a.mp4\"><script>", Site.File, "x", 0))
        assertTrue("<script>" !in page)
    }

    @Test
    fun longLines() {
        ReplyVideoLinks.find("https://" + "a".repeat(50_000))
        ReplyVideoLinks.find("http".repeat(12_500))
        assertTrue(ReplyVideoLinks.find(" https://youtu.be/".repeat(3_000)).isEmpty())
    }
}
