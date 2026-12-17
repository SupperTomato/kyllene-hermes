package dev.hermeskotlin.core.crash

import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CrashReportsPortTest {

    /** Text that must never leave the device: a chat's words, a token, a gateway's address. */
    private val chatText = "SENTINEL-chat-words-about-my-holiday"
    private val token = "sk-SENTINELsecretkey123456"
    private val address = "http://192.168.1.20:9119/api"

    private fun crash(): Throwable =
        IllegalStateException("reply was $chatText", RuntimeException("calling $address with $token"))

    private fun dir(): File = Files.createTempDirectory("crash-test").toFile().apply { deleteOnExit() }

    @Test
    fun aCrashIsKeptOnTheDeviceForTheNextLaunchUntilDismissed() {
        val folder = dir()
        val file = File(folder, "last-crash.json")
        val first = FileCrashReports(file, appVersion = "1.2.3", platform = "linux", clock = { 42_000L })
        assertNull(first.pending.value)
        first.record(Thread.currentThread(), crash())
        assertTrue(file.isFile)

        // The next launch reads it.
        val next = FileCrashReports(file, appVersion = "1.2.3", platform = "linux")
        val record = assertNotNull(next.pending.value)
        assertEquals("java.lang.IllegalStateException", record.type)
        assertEquals(42_000L, record.atMillis)
        assertEquals("1.2.3", record.appVersion)
        // Shown and copied redacted: no token, no address.
        val shown = record.reportText()
        assertFalse(token in shown)
        assertFalse("192.168.1.20" in shown)
        assertTrue("IllegalStateException" in shown)

        next.dismiss()
        assertNull(next.pending.value)
        assertFalse(file.exists())
        assertNull(FileCrashReports(file, "1.2.3", "linux").pending.value)
    }

    @Test
    fun crashesSinceTheLastOneLookedAtAreCounted() {
        val file = File(dir(), "last-crash.json")
        val reports = FileCrashReports(file, "1", "android")
        reports.record(Thread.currentThread(), crash())
        reports.record(Thread.currentThread(), IllegalArgumentException("again"))
        assertEquals(2, reports.pending.value?.count)
        assertEquals("java.lang.IllegalArgumentException", reports.pending.value?.type)
        // A system record older than the crash kept isn't put over it.
        reports.recordExit(CrashRecord.KIND_ANR, atMillis = 0, description = "input dispatching timed out")
        assertEquals(CrashRecord.KIND_CRASH, reports.pending.value?.kind)
    }

    @Test
    fun theBareTraceHasClassesAndFramesButNoMessages() {
        val bare = bareTrace(crash())
        assertTrue(bare.startsWith("java.lang.IllegalStateException\n"))
        assertTrue("Caused by: java.lang.RuntimeException" in bare)
        assertTrue("\tat dev.hermeskotlin.core.crash.CrashReportsPortTest" in bare)
        for (secret in listOf(chatText, token, address, "holiday", "reply was")) assertFalse(secret in bare, "$secret is in the bare trace")
    }

    @Test
    fun aReportGoesOnlyToTheCollectorSetAndCarriesNoMessages() = runTest {
        val sent = mutableListOf<Pair<String, String>>()
        val client = createHttpClient(MockEngine { request ->
            sent += request.url.toString() to request.body.toByteArray().decodeToString()
            respond("{}", HttpStatusCode.OK)
        })
        val record = crashRecordOf("SENTINEL-thread", crash(), 1_000L, "1.2.3", "android", "Android 17")
        val sender = CrashSender(client)
        assertFalse(sender.send("", record))
        assertFalse(sender.send("ftp://collector.test", record))
        assertTrue(sent.isEmpty())

        assertTrue(sender.send("https://collector.test:4318/", record))
        val (url, body) = sent.single()
        assertEquals("https://collector.test:4318/v1/logs", url)
        assertTrue("\"service.version\"" in body && "1.2.3" in body)
        assertTrue("java.lang.IllegalStateException" in body)
        for (secret in listOf(chatText, token, "192.168.1.20", "holiday", "SENTINEL-thread")) assertFalse(secret in body, "$secret was sent")
    }

    @Test
    fun theCollectorsAddressIsCheckedAndCompleted() {
        assertEquals("http://lan.test:4318/v1/logs", crashCollectorEndpoint("http://lan.test:4318"))
        assertEquals("https://c.test/otlp/v1/logs", crashCollectorEndpoint(" https://c.test/otlp/v1/logs "))
        assertNull(crashCollectorEndpoint("collector.test"))
        assertNull(crashCollectorEndpoint("https://"))
        assertNull(crashCollectorEndpoint("javascript:alert(1)"))
    }
}
