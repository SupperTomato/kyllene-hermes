package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** The operations console: inputs placed and checked, reads told from changes, the catalogue, the runner. */
class OpsConsoleTest {

    @Test
    fun operationsArePlacedInThePathQueryOrBody() {
        val get = OpsOperation("Timeline", OpsMethod.GET, "/api/sessions/{session_id}/timeline", listOf(OpsField("session_id", "Chat"), OpsField("limit", "Limit", OpsInput.Integer, required = false)))
        val prepared = get.prepare(mapOf("session_id" to "a b", "limit" to "5"), "work")
        assertEquals("/api/sessions/a%20b/timeline", prepared.path)
        assertEquals(listOf("limit" to "5", "profile" to "work"), prepared.query)
        assertTrue(prepared.body.isEmpty())

        val post = OpsOperation(
            "Policy", OpsMethod.POST, "/api/x",
            listOf(OpsField("rev", "Rev"), OpsField("on", "On", OpsInput.Boolean, group = "change"), OpsField("ids", "Ids", OpsInput.Lines, required = false)),
            fixed = mapOf("push" to false, "type" to "connector"),
            bodyProfile = true,
        )
        val body = post.prepare(mapOf("rev" to "3", "on" to "true", "ids" to "a\n\n b "), "p").body
        assertEquals(false, body["push"]!!.jsonPrimitive.boolean)
        assertEquals("connector", body["type"]!!.jsonPrimitive.content)
        assertTrue(body["change"]!!.jsonObject["on"]!!.jsonPrimitive.boolean)
        assertEquals(JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b"))), body["ids"])
        assertEquals("p", body["profile"]!!.jsonPrimitive.content)

        val rpc = OpsOperation("Ping", OpsMethod.RPC, "ping", hostWide = true)
        assertFalse("profile" in rpc.prepare(emptyMap(), "p").body)
    }

    @Test
    fun badInputIsRefusedBeforeAnythingIsSent() {
        val op = OpsOperation("x", OpsMethod.POST, "/api/x/{name}", listOf(OpsField("name", "Name"), OpsField("n", "N", OpsInput.Integer, required = false), OpsField("o", "O", OpsInput.Object, required = false)))
        assertFailsWith<IllegalArgumentException> { op.prepare(mapOf("name" to ""), null) }
        assertFailsWith<IllegalArgumentException> { op.prepare(mapOf("name" to ".."), null) }
        assertFailsWith<IllegalArgumentException> { op.prepare(mapOf("name" to "a", "n" to "1.5"), null) }
        assertFailsWith<IllegalArgumentException> { op.prepare(mapOf("name" to "a", "o" to "[1]"), null) }
        assertEquals(7L, op.prepare(mapOf("name" to "a", "n" to "7"), null).body["n"]!!.jsonPrimitive.long)
        val props = OpsField("env", "Env", OpsInput.Properties).value("A=1\nB=x=y")
        assertEquals("x=y", (props as JsonObject)["B"]!!.jsonPrimitive.content)
        assertFailsWith<IllegalArgumentException> { OpsField("env", "Env", OpsInput.Properties).value("A=1\nA=2") }
    }

    @Test
    fun readsAreToldApartFromChanges() {
        assertTrue(OpsOperation("", OpsMethod.GET, "/api/x").readOnly)
        assertTrue(OpsOperation("", OpsMethod.RPC, "session.foreign.list").readOnly)
        assertFalse(OpsOperation("", OpsMethod.RPC, "session.foreign.import").readOnly)
        assertFalse(OpsOperation("", OpsMethod.DELETE, "/api/x").readOnly)
        assertEquals("rpc ping", OpsOperation("", OpsMethod.RPC, "ping").signature)
    }

    @Test
    fun theCatalogueIsWellFormed() {
        val all = OpsCatalog.all
        assertTrue(all.size > 200, "catalogue has ${all.size}")
        assertEquals(all.size, all.map { it.signature }.toSet().size, "an operation is listed twice")
        for (op in all) {
            assertTrue(op.label.isNotBlank())
            if (op.method == OpsMethod.RPC) assertFalse(op.route.startsWith("/"), op.route) else assertTrue(op.route.startsWith("/api/"), op.route)
            // Every {part} of a path has a field to fill it.
            Regex("\\{(\\w+)}").findAll(op.route).forEach { m -> assertNotNull(op.fields.firstOrNull { it.key == m.groupValues[1] }, "${op.route} lacks ${m.value}") }
        }
        assertEquals(OpsArea.entries.filter { a -> OpsCatalog.areas.any { it.first == a } }, OpsCatalog.areas.map { it.first })
        assertTrue(OpsCatalog.search("webhook").isNotEmpty())
        assertTrue(OpsCatalog.search("zzz-nothing").isEmpty())
    }

    @Test
    fun theRunnerSendsRestOperationsAsPrepared() = runTest {
        val seen = mutableListOf<Triple<HttpMethod, String, String>>()
        val client = createHttpClient(MockEngine { req ->
            seen += Triple(req.method, req.url.encodedPath + "?" + req.url.encodedQuery, req.body.toByteArray().decodeToString())
            if (req.method == HttpMethod.Delete) respond("", HttpStatusCode.OK) else respond("""{"ok":true}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val connection = dev.hermeskotlin.core.connection.GatewayConnection(
            dev.hermeskotlin.core.auth.AuthApi(client, dev.hermeskotlin.core.auth.PersistentCookiesStorage(dev.hermeskotlin.core.storage.InMemoryKeyValueStore())),
            { _, _ -> error("not connecting in tests") },
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
        val runner = OpsRunner(client, connection)
        val url = GatewayUrl.parse("https://hermes.example.ts.net")

        val read = runner.run(url, "p", OpsOperation("Hooks", OpsMethod.GET, "/api/ops/hooks"), emptyMap())
        val delete = runner.run(url, "p", OpsOperation("Hook", OpsMethod.DELETE, "/api/ops/hooks", listOf(OpsField("event", "E"), OpsField("command", "C"))), mapOf("event" to "e", "command" to "c"))
        val bad = runner.run(url, "p", OpsOperation("x", OpsMethod.POST, "/api/x", listOf(OpsField("n", "N", OpsInput.Integer))), mapOf("n" to "x"))
        val rpc = runner.run(url, "p", OpsOperation("Ping", OpsMethod.RPC, "ping"), emptyMap())

        assertTrue(assertIs<ApiResult.Success<*>>(read).value.toString().contains("ok"))
        assertIs<ApiResult.Success<*>>(delete)
        assertEquals(400, assertIs<ApiResult.Failed>(bad).status)
        // Not connected: refused before anything is sent.
        assertIs<ApiResult.Failed>(rpc)
        assertEquals(2, seen.size)
        assertEquals("/api/ops/hooks?profile=p", seen[0].second)
        assertEquals(HttpMethod.Delete, seen[1].first)
        assertEquals("c", Json.parseToJsonElement(seen[1].third).jsonObject["command"]!!.jsonPrimitive.content)
    }
}
