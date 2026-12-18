package dev.hermeskotlin.core.diagnostics

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.crash.CrashRecord
import dev.hermeskotlin.core.settings.AppSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Ops4DiagnosticsBundleTest {
    private fun input(events: String = "", timing: String? = null, crash: CrashRecord? = null) = Ops4DiagnosticsBundle.Input(
        appVersion = "9.9.9",
        platform = "android",
        builtAtMillis = 0,
        deviceLines = listOf("Android 17 (API 37)"),
        connection = Ops4DiagnosticsBundle.connectionWords(ConnectionState.Failed("No route to https://gateway.fixture.example:9119", dev.hermeskotlin.core.network.GatewayFailure.Other)),
        gatewayCount = 2,
        settings = AppSettings(),
        events = events,
        timing = timing,
        crash = crash,
    )

    @Test
    fun theFilesAreNamedAndOnlyWhatExistsIsIn() {
        assertEquals(listOf("README.txt", "device.txt", "connection.txt", "events.txt"), Ops4DiagnosticsBundle.files(input()).map { it.first })
        val all = Ops4DiagnosticsBundle.files(input(timing = "t", crash = CrashRecord(atMillis = 0, type = "IllegalStateException", bare = "java.lang.IllegalStateException\n\tat a.B.c(B.kt:1)")))
        assertEquals(listOf("README.txt", "device.txt", "connection.txt", "events.txt", "timing.txt", "crash.txt"), all.map { it.first })
    }

    @Test
    fun noAddressKeyOrMessageTextGetsIn() {
        val leaky = "connected to https://gateway.fixture.example token=made-up-secret 192.0.2.7 someone@fixture.example"
        val crash = CrashRecord(atMillis = 0, trace = "IllegalStateException: made-up-private-words", bare = "java.lang.IllegalStateException")
        val text = Ops4DiagnosticsBundle.files(input(events = leaky, timing = leaky, crash = crash)).joinToString("\n") { it.second }
        for (secret in listOf("gateway.fixture.example", "made-up-secret", "192.0.2.7", "someone@", "made-up-private-words")) {
            assertFalse(secret in text, "$secret is in the bundle")
        }
        // The connection's own words (which can quote an address) are left out; only its kind is said.
        assertTrue("failed: Other" in text)
    }

    @Test
    fun theZipOpensWithEveryFile() {
        val bytes = Ops4DiagnosticsBundle.zip(input(timing = "t"))
        val names = java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.map { it.name }.toList()
        }
        assertEquals(listOf("README.txt", "device.txt", "connection.txt", "events.txt", "timing.txt"), names)
        assertTrue(Ops4DiagnosticsBundle.fileName(0).startsWith("luna-diagnostics-1970-01-01"))
    }
}
