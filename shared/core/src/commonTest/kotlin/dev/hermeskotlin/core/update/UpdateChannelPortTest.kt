package dev.hermeskotlin.core.update

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateChannelPortTest {

    private val hex = "a".repeat(64)
    private val other = "b".repeat(64)

    @Test
    fun checksumsAreReadFromGithubsDigestAndFromSha256sumLines() {
        assertEquals(hex, parseSha256("sha256:$hex"))
        assertEquals(hex, parseSha256("$hex  kyllene-1.0.0.apk\n"))
        assertEquals(hex, parseSha256("${hex.uppercase()} *kyllene-1.0.0.apk"))
        assertNull(parseSha256("sha1:abcdef"))
        assertNull(parseSha256("not a checksum"))
        assertNull(parseSha256(null))
        assertTrue(sha256Matches("sha256:$hex", hex))
        assertFalse(sha256Matches(hex, other))
        assertFalse(sha256Matches(null, hex))
        assertEquals("00ff10", hexOf(byteArrayOf(0, -1, 16)))
    }

    @Test
    fun wifiOnlyWaitsOnMeteredNetworksAndUnderDataSaver() {
        assertEquals(UpdateNetwork.Go, updateNetworkDecision(wifiOnly = false, unmetered = false, dataSaver = true))
        assertEquals(UpdateNetwork.Go, updateNetworkDecision(wifiOnly = true, unmetered = true, dataSaver = false))
        assertEquals(UpdateNetwork.WaitForWifi, updateNetworkDecision(wifiOnly = true, unmetered = false, dataSaver = false))
        assertEquals(UpdateNetwork.WaitForWifi, updateNetworkDecision(wifiOnly = true, unmetered = true, dataSaver = true))
    }

    @Test
    fun preReleasesOrderBeforeTheirReleaseAndByNumber() {
        assertTrue(isNewerRelease("1.3.0", "1.3.0-beta.2"))
        assertFalse(isNewerRelease("1.3.0-beta.2", "1.3.0"))
        assertTrue(isNewerRelease("1.3.0-beta.10", "1.3.0-beta.2"))
        assertTrue(isNewerRelease("v1.3.0-rc.1", "1.3.0-beta.9"))
        assertTrue(isNewerRelease("1.3.0-beta.1", "1.2.9"))
        assertFalse(isNewerRelease("1.2.0", "1.2.0"))
        assertFalse(isNewerRelease("nightly", "1.2.0"))
    }

    @Test
    fun aReleaseCarriesItsDownloadsChecksum() {
        val release = HermesJson.parseToJsonElement(
            """{"tag_name":"v2.0.0","html_url":"https://github.com/o/r/releases/tag/v2.0.0","prerelease":true,"assets":[
                {"name":"kyllene-2.0.0.apk","browser_download_url":"https://x/a.apk","digest":"sha256:$hex"},
                {"name":"kyllene-2.0.0.apk.sha256","browser_download_url":"https://x/a.apk.sha256"},
                {"name":"kyllene-desktop-2.0.0.msi","browser_download_url":"https://x/a.msi"}]}""",
        ) as JsonObject
        val phone = parseRelease(release, listOf("arm64-v8a"))!!
        assertEquals(hex, phone.sha256)
        assertEquals("https://x/a.apk.sha256", phone.checksumUrl)
        assertTrue(phone.prerelease)
        assertTrue(phone.verifiable)
        // A download with neither: not verifiable, so it goes to the browser as before.
        val desktop = parseRelease(release, emptyList(), installer = ".msi")!!
        assertNull(desktop.sha256)
        assertNull(desktop.checksumUrl)
        assertFalse(desktop.verifiable)
    }

    @Test
    fun thePreReleaseChannelTakesTheNewestReleaseAndSkipsDrafts() {
        val list = HermesJson.parseToJsonElement(
            """[{"tag_name":"v1.4.0-beta.1","prerelease":true},{"tag_name":"v1.5.0","draft":true},
                {"tag_name":"v1.3.2"},{"tag_name":"nightly"}]""",
        ) as JsonArray
        assertEquals("v1.4.0-beta.1", (newestRelease(list)!!["tag_name"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertNull(newestRelease(JsonArray(emptyList())))
    }

    private fun releaseJson(tag: String, prerelease: Boolean = false) =
        """{"tag_name":"$tag","html_url":"https://github.com/o/r/releases/tag/$tag","prerelease":$prerelease,
            "assets":[{"name":"kyllene-x.apk","browser_download_url":"https://x/a.apk"}]}"""

    @Test
    fun eachChannelAsksItsOwnListAndOffersWhatItFollows() = runTest {
        val asked = mutableListOf<String>()
        val client = createHttpClient(MockEngine { request ->
            asked += request.url.encodedPath + (request.url.encodedQuery.let { if (it.isEmpty()) "" else "?$it" })
            val body = if (request.url.encodedPath.endsWith("/latest")) releaseJson("v1.3.0")
            else "[${releaseJson("v1.4.0-beta.1", true)},${releaseJson("v1.3.0")}]"
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val checker = UpdateChecker(client, InMemoryKeyValueStore(), abis = listOf("arm64-v8a"))
        assertEquals("1.3.0", checker.check("o/r", "1.2.0", UpdateChannel.Stable)?.version)
        val beta = checker.check("o/r", "1.3.0", UpdateChannel.PreRelease)
        assertEquals("1.4.0-beta.1", beta?.version)
        assertTrue(beta!!.prerelease)
        // A stable install on the stable channel isn't offered the beta.
        assertNull(checker.check("o/r", "1.3.0", UpdateChannel.Stable))
        assertEquals(listOf("/repos/o/r/releases/latest", "/repos/o/r/releases?per_page=20", "/repos/o/r/releases/latest"), asked)
    }

    @Test
    fun githubIsAskedAtMostEverySixHoursAndThenWithItsEtag() = runTest {
        var now = 1_000_000L
        val etags = mutableListOf<String?>()
        var notModified = false
        val client = createHttpClient(MockEngine { request ->
            etags += request.headers[HttpHeaders.IfNoneMatch]
            if (notModified) respond("", HttpStatusCode.NotModified)
            else respond(releaseJson("v1.3.0"), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType to listOf("application/json"), HttpHeaders.ETag to listOf("\"e1\"")))
        })
        val store = InMemoryKeyValueStore()
        val checker = UpdateChecker(client, store, abis = emptyList(), clock = { now })
        assertEquals("1.3.0", checker.check("o/r", "1.2.0")?.version)
        // Within six hours, and in a new launch with the same store: no request.
        now += CHECK_INTERVAL_MILLIS - 1
        assertEquals("1.3.0", UpdateChecker(client, store, abis = emptyList(), clock = { now }).check("o/r", "1.2.0")?.version)
        assertEquals(1, etags.size)
        // After that, asked again with the ETag; a 304 keeps the release it had.
        now += 2
        notModified = true
        assertEquals("1.3.0", checker.check("o/r", "1.2.0")?.version)
        assertEquals(listOf(null, "\"e1\""), etags)
    }

    @Test
    fun whatsNewShowsTheNotesSinceTheLastVersionSeenOnce() = runTest {
        var requests = 0
        val client = createHttpClient(MockEngine {
            requests++
            respond(
                """[{"tag_name":"v1.4.0","name":"Bigger","body":"- four"},{"tag_name":"v1.3.0","body":"- three"},
                    {"tag_name":"v1.2.0","body":"- two"},{"tag_name":"v1.5.0","body":"- five, not installed yet"},
                    {"tag_name":"v1.3.5","draft":true,"body":"- draft"}]""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
        })
        val store = InMemoryKeyValueStore()
        val whatsNew = WhatsNew(client, store)
        // A first install only notes its version.
        assertNull(whatsNew.notesFor("o/r", "1.2.0"))
        assertEquals(0, requests)
        val notes = whatsNew.notesFor("o/r", "1.4.0")!!
        assertEquals("1.2.0", notes.since)
        assertEquals(listOf("1.4.0", "1.3.0"), notes.notes.map { it.version })
        assertEquals("Bigger", notes.notes.first().title)
        assertEquals("v1.3.0", notes.notes.last().title)
        // Not marked seen: shown again until it is.
        assertTrue(whatsNew.notesFor("o/r", "1.4.0") != null)
        whatsNew.markSeen("1.4.0")
        assertNull(whatsNew.notesFor("o/r", "1.4.0"))
    }

    @Test
    fun aLocalBuildWithNoRepoNeverAsksForNotes() = runTest {
        var requests = 0
        val client = createHttpClient(MockEngine { requests++; respond("[]", HttpStatusCode.OK) })
        val whatsNew = WhatsNew(client, InMemoryKeyValueStore())
        assertNull(whatsNew.notesFor(null, "1.0.0"))
        assertNull(whatsNew.notesFor("", "2.0.0"))
        assertNull(whatsNew.notesFor(null, "3.0.0"))
        assertEquals(0, requests)
    }
}
