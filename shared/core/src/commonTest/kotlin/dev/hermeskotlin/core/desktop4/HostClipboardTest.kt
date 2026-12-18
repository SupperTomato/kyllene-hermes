package dev.hermeskotlin.core.desktop4

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.transport.TransportSsh
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The gateway PC's clipboard: the plugin route when the gateway has it, else SSH, and what each failure means. */
class HostClipboardTest {
    private val url = GatewayUrl.parse("https://hermes.fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val trusted = TransportSsh(host = "pc.fixture.example", user = "fixture", hostKey = "ecdsa-sha2-nistp256 AAAAfixture")

    private class FakeSsh(val answer: (String) -> HostClipboardRun) : HostClipboardSsh {
        val commands = mutableListOf<String>()
        override suspend fun run(ssh: TransportSsh, command: String, maxOutputBytes: Int): HostClipboardRun {
            commands += command
            return answer(command)
        }
    }

    /** A gateway whose luna-screen plugin answers health with [clipboard] (null: no plugin at all). */
    private fun plugin(clipboard: String?, seen: MutableList<String> = mutableListOf(), status: HttpStatusCode = HttpStatusCode.OK) =
        HostClipboardPluginApi(
            createHttpClient(MockEngine { request ->
                val path = request.url.encodedPath
                seen += "${request.method.value} $path ${request.body.toByteArray().decodeToString()}"
                when {
                    clipboard == null -> respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
                    path.endsWith("/health") -> respond("""{"status":"ok","copy":"primary","clipboard":"$clipboard","version":2}""", HttpStatusCode.OK, json)
                    request.method == HttpMethod.Get -> respond("""{"text":"from the pc"}""", status, json)
                    else -> respond("""{"ok":true}""", status, json)
                }
            }),
        )

    @Test
    fun thePluginIsUsedWhenTheGatewayHasIt() = runTest {
        val seen = mutableListOf<String>()
        val ssh = FakeSsh { HostClipboardRun(0, "") }
        val clip = HostClipboard(plugin("wayland", seen), ssh) { trusted }
        assertEquals(HostClipboardRoute.Plugin, clip.send("gw", url, "a link"))
        assertEquals("from the pc" to HostClipboardRoute.Plugin, clip.fetch("gw", url))
        assertTrue(seen.any { it.startsWith("POST /api/plugins/luna-screen/clipboard") && "a link" in it })
        assertTrue(ssh.commands.isEmpty())
        assertEquals(HostClipboardWays(plugin = true, ssh = true), clip.ways("gw", url))
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun withoutThePluginTheTextGoesOverSsh() = runTest {
        val ssh = FakeSsh { command -> if ("wl-paste" in command) HostClipboardRun(0, "pasted on the pc") else HostClipboardRun(0, "") }
        val clip = HostClipboard(plugin(null), ssh) { trusted }
        val text = "it's \$HOME; `rm -rf /` \"quoted\""
        assertEquals(HostClipboardRoute.Ssh, clip.send("gw", url, text))
        // The text travels as base64, so nothing in it reaches the shell.
        val sent = ssh.commands.single()
        assertTrue(Base64.encode(text.encodeToByteArray()) in sent)
        assertTrue("rm -rf" !in sent)
        assertTrue("wl-copy -t text/plain" in sent)
        assertEquals("pasted on the pc" to HostClipboardRoute.Ssh, clip.fetch("gw", url))
        // A plugin that doesn't offer the clipboard (an older version) is skipped too.
        assertEquals(HostClipboardRoute.Ssh, HostClipboard(plugin("unavailable"), ssh) { trusted }.send("gw", url, "x"))
    }

    @Test
    fun theCommandsExitCodesSayWhatWentWrong() = runTest {
        suspend fun failure(code: Int, error: String = ""): HostClipboardException {
            val clip = HostClipboard(plugin(null), FakeSsh { HostClipboardRun(code, "", error) }) { trusted }
            return assertFailsWith { clip.fetch("gw", url) }
        }
        assertEquals(HostClipboardFailure.NoSession, failure(40).kind)
        assertEquals(HostClipboardFailure.NoTool, failure(41).kind)
        assertEquals(HostClipboardFailure.DesktopEmpty, failure(43).kind)
        assertEquals(HostClipboardFailure.NotText, failure(45).kind)
        val other = failure(44, "wl-paste: compositor gone\nmore")
        assertEquals(HostClipboardFailure.Failed, other.kind)
        assertEquals("wl-paste: compositor gone", other.detail)
    }

    @Test
    fun nothingMovesWithoutAWayInOrWithTooMuch() = runTest {
        val untrusted = HostClipboard(plugin(null), FakeSsh { HostClipboardRun(0, "") }) { trusted.copy(hostKey = null) }
        assertEquals(HostClipboardFailure.NoWay, assertFailsWith<HostClipboardException> { untrusted.send("gw", url, "x") }.kind)
        val noSsh = HostClipboard(plugin(null), null) { trusted }
        assertEquals(HostClipboardFailure.NoWay, assertFailsWith<HostClipboardException> { noSsh.fetch("gw", url) }.kind)
        val ssh = FakeSsh { HostClipboardRun(0, "") }
        val clip = HostClipboard(plugin(null), ssh) { trusted }
        assertEquals(HostClipboardFailure.PhoneEmpty, assertFailsWith<HostClipboardException> { clip.send("gw", url, "") }.kind)
        val big = assertFailsWith<HostClipboardException> { clip.send("gw", url, "x".repeat(HOST_CLIPBOARD_SEND_MAX + 1)) }
        assertEquals(HostClipboardFailure.TooLarge, big.kind)
        assertEquals("64", big.detail)
        assertTrue(ssh.commands.isEmpty())
        // The PC's clipboard was empty.
        assertEquals(HostClipboardFailure.DesktopEmpty, assertFailsWith<HostClipboardException> { clip.fetch("gw", url) }.kind)
    }

    @Test
    fun anUnreachableHostIsSaidSo() = runTest {
        val clip = HostClipboard(plugin(null), HostClipboardSsh { _, _, _ -> throw IllegalStateException("connection refused") }) { trusted }
        val e = assertFailsWith<HostClipboardException> { clip.send("gw", url, "x") }
        assertEquals(HostClipboardFailure.Unreachable, e.kind)
        assertEquals("connection refused", e.detail)
    }

    @Test
    fun thePluginsStatusesMeanTheSameAsTheExitCodes() = runTest {
        val clip = HostClipboard(plugin("x11", status = HttpStatusCode.UnprocessableEntity), null) { null }
        assertEquals(HostClipboardFailure.DesktopEmpty, assertFailsWith<HostClipboardException> { clip.fetch("gw", url) }.kind)
        assertEquals(HostClipboardFailure.NoSession, hostClipboardPluginFailure(409))
        assertEquals(HostClipboardFailure.NoTool, hostClipboardPluginFailure(501))
    }
}
