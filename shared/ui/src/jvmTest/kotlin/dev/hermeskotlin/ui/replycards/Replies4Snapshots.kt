package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import dev.hermeskotlin.core.replycards.JsonTree
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pictures of round 4's reply views (build/magpie-snapshots/replies4-*.png), Night and Dawn at phone width: evidence
 * cards, reply formats (a transit trip, a flight comparison, a draft), the JSON tree, and a table sorted by a header's
 * tap and scrolled with its first column pinned.
 */
@OptIn(ExperimentalTestApi::class)
class Replies4Snapshots {
    private val modes = listOf("night" to true, "dawn" to false)

    @Composable
    private fun Reply(markdown: String) {
        CompositionLocalProvider(
            LocalReplyFenceRenderers provides Replies4FenceRenderers + ReplyCardsFenceRenderers + DefaultReplyFenceRenderers,
            LocalReplyTableOptions provides ReplyTableOptions(sortable = true, pinFirstColumn = true),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { MarkdownText(markdown) }
        }
    }

    @Test
    fun evidenceCards() {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("replies4-evidence-$mode", heightDp = 1500, dark = dark) { Reply(EVIDENCE) }
            assertTrue(file.length() > 1000)
        }
    }

    @Test
    fun replyFormats() {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("replies4-formats-$mode", heightDp = 1700, dark = dark) {
                // In a chat, so the draft offers Approve.
                val chat = dev.hermeskotlin.ui.proactive.ProactiveChatRef(dev.hermeskotlin.core.gateway.GatewayUrl.parse("https://gateway.fixture.example"), null, null, null)
                CompositionLocalProvider(dev.hermeskotlin.ui.proactive.LocalProactiveChat provides chat) { Reply(FORMATS) }
            }
            assertTrue(file.length() > 1000)
        }
    }

    @Test
    fun jsonTree() {
        val root = JsonTree.parse(JSON)!!
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("replies4-json-tree-$mode", heightDp = 560, dark = dark) {
                Box(Modifier.padding(12.dp)) { JsonTreeView(root) }
            }
            assertTrue(file.length() > 1000)
        }
    }

    /** The table as drawn (Night and Dawn, phone and cover screen): as written, sorted by Price, and scrolled past it. */
    @Test
    fun tables() {
        for ((mode, dark) in modes) for ((size, w, h) in listOf(Triple("phone", 360, 330), Triple("cover", 340, 350))) {
            for (state in listOf("unsorted", "sorted", "scrolled")) tableShot("replies4-table-$state-$size-$mode", dark, w, h) {
                if (state != "unsorted") {
                    onNodeWithText("Price", substring = true, useUnmergedTree = true).performClick()
                    waitForIdle()
                }
                if (state == "scrolled") {
                    // From well right of the pinned column back to its edge, slowly: no fling.
                    onNodeWithText("Lisbon", substring = true, useUnmergedTree = true).performTouchInput {
                        swipe(start = Offset(right + 440f, centerY), end = Offset(right - 20f, centerY), durationMillis = 600)
                    }
                    waitForIdle()
                }
            }
        }
    }

    @Test
    fun formatsOnTheCoverScreen() {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("replies4-formats-cover-$mode", widthDp = 340, heightDp = 350, dark = dark) {
                val chat = dev.hermeskotlin.ui.proactive.ProactiveChatRef(dev.hermeskotlin.core.gateway.GatewayUrl.parse("https://gateway.fixture.example"), null, null, null)
                // As in a chat, which scrolls: a column held to the screen's height would squeeze the last card it reaches.
                androidx.compose.foundation.layout.Box(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    CompositionLocalProvider(dev.hermeskotlin.ui.proactive.LocalProactiveChat provides chat) { Reply(FORMATS) }
                }
            }
            assertTrue(file.length() > 1000)
        }
    }

    private fun tableShot(name: String, dark: Boolean, widthDp: Int, heightDp: Int, act: androidx.compose.ui.test.ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = widthDp * 2, height = heightDp * 2) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) {
                    hermesTheme(AccentPalette.Gold)(if (dark) MoonlightNight else MoonlightDawn) {
                        CompositionLocalProvider(LocalLunaMotion provides false, LocalAccentPalette provides AccentPalette.Gold) {
                            SkyBackground(Modifier.size(widthDp.dp, heightDp.dp).testTag("reply")) { Reply(TABLE) }
                        }
                    }
                }
            }
            waitForIdle()
            act()
            val image = onNodeWithTag("reply").captureToImage()
            val out = File("build/magpie-snapshots/$name.png").absoluteFile
            out.parentFile.mkdirs()
            out.writeBytes(requireNotNull(Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)).bytes)
            assertTrue(out.length() > 1000)
        }

    private companion object {
        val EVIDENCE = """
            Both sources agree the harbour closes early in winter.

            ```source-card
            [{"title":"Winter timetable for the harbour","url":"https://news.fixture.example/harbour-winter","publisher":"Fixture Daily","date":"2026-11-02","quote":"From December the last ferry leaves at 18:00.","note":"The official notice"},
             {"title":"Harbour FAQ","url":"https://port.fixture.example/faq","date":"2026-10-15","quote":"Winter hours apply from 1 December."}]
            ```

            ```quote-whatsapp
            from: Sam Fixture
            chat: Sailing club
            time: Tue 18:42
            text: Last ferry is at 6 now, don’t miss it!
            ```

            ```quote-email
            From: harbour@fixture.example
            Subject: Winter hours
            Date: 2 Nov 2026

            Dear member, winter hours start on 1 December…
            ```

            ```quote-file
            path: notes/ferries.md
            lines: 12-14
            text:
            - last ferry: 18:00
            - first ferry: 07:30
            ```
        """.trimIndent()

        val FORMATS = """
            Here is the trip:

            ```luna-format
            {"format":"transit","title":"Central → Airport","summary":"52 min · 1 change","legs":[{"mode":"walk","from":"Home","to":"Central","duration":"6 min"},{"mode":"train","line":"S1","from":"Central","to":"Docks","depart":"08:12","arrive":"08:24","platform":"3","stops":["Park","Market"]},{"mode":"bus","line":"88","from":"Docks","to":"Airport","depart":"08:31","arrive":"09:04","stops":[{"name":"Harbour","time":"08:40"}],"note":"Every 10 min"}]}
            ```

            ```luna-format
            {"format":"flights","title":"Lisbon → Oslo, 12 Mar","items":[{"flight":"FX 210","depart":"07:05","arrive":"12:40","duration":"4h 35m","stops":"0","price":"€182"},{"flight":"FX 488","depart":"10:20","arrive":"17:55","duration":"6h 35m","stops":"1","price":"€139"}]}
            ```

            ```luna-format-draft
            {"id":"parcel","name":"Parcel status","layout":"fields","description":"Where a parcel is","fields":[{"key":"status","label":"Status"},{"key":"eta","label":"Arrives"},{"key":"carrier","label":"Carrier"}],"sample":{"title":"Order 1042","status":"Out for delivery","eta":"Today 14:00–16:00","carrier":"Fixture Post"}}
            ```
        """.trimIndent()

        const val JSON = """{"id":42,"name":"Luna","tags":["phone","desktop"],"owner":{"handle":"fixture","verified":true,"since":null},"limits":{"daily":1500,"burst":12.5}}"""

        val TABLE = """
            | City | Price | Airline | Flight | Departs | Arrives | Stops | Baggage |
            | --- | ---: | --- | --- | --- | --- | --- | --- |
            | Lisbon | €182 | Fixture Airways | FX 210 | 07:05 | 12:40 | 0 | one cabin bag |
            | Porto | €139 | Example Air | FX 488 | 10:20 | 17:55 | 1 | cabin and hold |
            | Faro | €205 | Fixture Airways | FX 902 | 18:45 | 00:10 | 0 | one cabin bag |
        """.trimIndent()
    }
}
