package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.cron.CronBlueprintsApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The gateway-admin REST clients against a fake gateway: the routes, the bodies sent and the answers read. */
class AdminApisTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /** A request as the fake gateway saw it. */
    private class Seen(val method: HttpMethod, val path: String, val query: String, val body: String)

    private fun fake(seen: MutableList<Seen>, answer: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        createHttpClient(MockEngine { request ->
            seen += Seen(request.method, request.url.encodedPath, request.url.encodedQuery, request.body.toByteArray().decodeToString())
            answer(request)
        })

    private fun Seen.json(): JsonObject = Json.parseToJsonElement(body).jsonObject

    @Test
    fun logsAskTheGatewayToFilterAndReadTheLines() = runTest {
        val seen = mutableListOf<Seen>()
        val api = MaintenanceApi(fake(seen) { respond("""{"file":"errors","lines":["a","b"]}""", HttpStatusCode.OK, json) })

        val log = assertIs<ApiResult.Success<GatewayLog>>(api.logs(url, "work", "errors", lines = 9999, level = "ALL", search = "  boom ")).value

        assertEquals(listOf("a", "b"), log.lines)
        assertEquals("/api/logs", seen.single().path)
        // Lines are capped as the route caps them; ALL is no filter; the search is trimmed.
        assertEquals("profile=work&file=errors&lines=500&search=boom", seen.single().query)
    }

    @Test
    fun actionStatusReadsRunningAndExitCode() = runTest {
        val seen = mutableListOf<Seen>()
        val api = MaintenanceApi(fake(seen) { respond("""{"name":"doctor","running":false,"exit_code":0,"lines":["ok"],"pid":null}""", HttpStatusCode.OK, json) })

        val status = assertIs<ApiResult.Success<AdminActionStatus>>(api.actionStatus(url, "doctor", null)).value

        assertTrue(status.succeeded)
        assertEquals("/api/actions/doctor/status", seen.single().path)
    }

    @Test
    fun restartAndDrainPostToTheirRoutes() = runTest {
        val seen = mutableListOf<Seen>()
        val api = MaintenanceApi(fake(seen) { respond("""{"ok":true,"name":"gateway-restart"}""", HttpStatusCode.OK, json) })

        assertIs<ApiResult.Success<AdminActionStart>>(api.restart(url, "work"))
        api.drain(url, cancel = true)

        assertEquals(HttpMethod.Post, seen[0].method)
        assertEquals("/api/gateway/restart", seen[0].path)
        assertEquals("profile=work", seen[0].query)
        assertEquals("cancel", seen[1].json()["action"]?.jsonPrimitive?.content)
    }

    @Test
    fun aRefusedUpdateSaysWhy() = runTest {
        val api = MaintenanceApi(fake(mutableListOf()) {
            respond("""{"ok":false,"error":"managed_install","message":"Update it with pip."}""", HttpStatusCode.OK, json)
        })

        val start = assertIs<ApiResult.Success<AdminActionStart>>(api.startUpdate(url)).value

        assertFalse(start.ok)
        assertEquals("Update it with pip.", start.message)
    }

    @Test
    fun envKeysAreReadMaskedAndSetOnesComeFirst() = runTest {
        val api = ProvidersApi(fake(mutableListOf()) {
            respond(
                """{"ZED_KEY":{"is_set":false,"redacted_value":null,"description":"z"},
                   "OPENAI_API_KEY":{"is_set":true,"redacted_value":"sk-...abcd","provider_label":"OpenAI","is_password":true},
                   "TELEGRAM_BOT_TOKEN":{"is_set":true,"redacted_value":"12...xy","channel_managed":true}}""",
                HttpStatusCode.OK, json,
            )
        })

        val keys = assertIs<ApiResult.Success<List<EnvKey>>>(api.envKeys(url, null)).value

        assertEquals(listOf("OPENAI_API_KEY", "TELEGRAM_BOT_TOKEN", "ZED_KEY"), keys.map { it.name })
        assertEquals("sk-...abcd", keys[0].redactedValue)
        assertTrue(keys[1].channelManaged)
    }

    @Test
    fun aKeyIsWrittenWithItsProfile() = runTest {
        val seen = mutableListOf<Seen>()
        val api = ProvidersApi(fake(seen) { respond("""{"ok":true}""", HttpStatusCode.OK, json) })

        api.setEnvKey(url, "work", "OPENAI_API_KEY", "typed-value")
        api.deleteEnvKey(url, "work", "OPENAI_API_KEY")

        assertEquals(HttpMethod.Put, seen[0].method)
        assertEquals("typed-value", seen[0].json()["value"]?.jsonPrimitive?.content)
        assertEquals("work", seen[0].json()["profile"]?.jsonPrimitive?.content)
        assertEquals(HttpMethod.Delete, seen[1].method)
        assertNull(seen[1].json()["value"])
    }

    @Test
    fun aCostlyModelIsHeldUntilConfirmed() = runTest {
        val seen = mutableListOf<Seen>()
        val api = ProvidersApi(fake(seen) {
            // The request is seen before it's answered.
            if (seen.last().json()["confirm_expensive_model"] == null) {
                respond("""{"ok":false,"confirm_required":true,"confirm_message":"This one is pricey."}""", HttpStatusCode.OK, json)
            } else {
                respond("""{"scope":"main","provider":"openrouter","model":"big"}""", HttpStatusCode.OK, json)
            }
        })

        val held = assertIs<ApiResult.Success<ModelAssignment>>(api.setModel(url, null, "openrouter", "big", null, confirmed = false)).value
        val saved = assertIs<ApiResult.Success<ModelAssignment>>(api.setModel(url, null, "openrouter", "big", null, confirmed = true)).value

        assertTrue(held.confirmRequired)
        assertEquals("This one is pricey.", held.confirmMessage)
        assertFalse(saved.confirmRequired)
        assertTrue(saved.ok)
        assertEquals("main", seen[0].json()["scope"]?.jsonPrimitive?.content)
    }

    @Test
    fun variableNamesAreCheckedAsTheGatewayDoes() {
        assertTrue(ProvidersApi.validKeyName("MY_API_KEY"))
        assertFalse(ProvidersApi.validKeyName("1KEY"))
        assertFalse(ProvidersApi.validKeyName("MY KEY"))
    }

    @Test
    fun anMcpServerIsAddedFromACommandLine() {
        val words = McpAdminApi.splitCommand("""npx -y "@scope/server name" --flag 'a b'""")
        val body = McpAdminApi.addBody(
            McpServerDraft(name = " gh ", command = words.first(), args = words.drop(1), env = McpAdminApi.parseEnvLines("A=1\nnot a line\n B = two ")),
            profile = "work",
        )

        assertEquals(listOf("npx", "-y", "@scope/server name", "--flag", "a b"), words)
        assertEquals("gh", body["name"]?.jsonPrimitive?.content)
        assertEquals(4, body["args"]?.jsonArray?.size)
        assertEquals("two", body["env"]?.jsonObject?.get("B")?.jsonPrimitive?.content)
        assertNull(body["url"])
        assertNull(body["bearer_token"])
    }

    @Test
    fun mcpServersReadTheirToolFilter() = runTest {
        val api = McpAdminApi(fake(mutableListOf()) {
            respond(
                """{"servers":[{"name":"gh","transport":"http","url":"https://x/mcp","auth":"oauth","enabled":true,"tools":{"exclude":["delete_repo"]}},
                   {"name":"fs","transport":"stdio","command":"npx","args":["fs"],"tools":{"include":["read"]},"plugin":"p"}]}""",
                HttpStatusCode.OK, json,
            )
        })

        val servers = assertIs<ApiResult.Success<List<McpServerInfo>>>(api.servers(url, null)).value

        assertEquals(setOf("delete_repo"), servers[0].excludedTools)
        assertNull(servers[0].includedTools)
        assertEquals(setOf("read"), servers[1].includedTools)
        assertTrue(servers[1].fromPlugin)
        assertEquals("npx fs", servers[1].target)
    }

    @Test
    fun memorySettingsGoAsValues() = runTest {
        val seen = mutableListOf<Seen>()
        val api = MemoryAdminApi(fake(seen) { respond("""{"ok":true}""", HttpStatusCode.OK, json) })

        api.saveConfig(url, null, "honcho", mapOf("workspace" to "w1"))
        api.reset(url, null, "all")

        assertEquals("/api/memory/providers/honcho/config", seen[0].path)
        assertEquals("w1", seen[0].json()["values"]?.jsonObject?.get("workspace")?.jsonPrimitive?.content)
        assertEquals("all", seen[1].json()["target"]?.jsonPrimitive?.content)
    }

    @Test
    fun pairingIsApprovedByRequestOrCode() = runTest {
        val seen = mutableListOf<Seen>()
        val api = MessagingAdminApi(fake(seen) { respond("""{"ok":true}""", HttpStatusCode.OK, json) })

        api.approve(url, null, "telegram", requestId = "r1")
        api.approve(url, null, "telegram", code = " ABC123 ")

        assertEquals("r1", seen[0].json()["request_id"]?.jsonPrimitive?.content)
        assertNull(seen[0].json()["code"])
        assertEquals("ABC123", seen[1].json()["code"]?.jsonPrimitive?.content)
    }

    @Test
    fun platformKeysSendOnlyWhatWasTyped() = runTest {
        val seen = mutableListOf<Seen>()
        val api = MessagingAdminApi(fake(seen) { respond("""{"ok":true}""", HttpStatusCode.OK, json) })

        api.updatePlatform(url, null, "discord", env = mapOf("DISCORD_BOT_TOKEN" to "t", "DISCORD_ALLOWED_USERS" to ""))

        val env = seen.single().json()["env"]!!.jsonObject
        assertEquals(setOf("DISCORD_BOT_TOKEN"), env.keys)
        assertNull(seen.single().json()["enabled"])
    }

    @Test
    fun pruneIsPreviewedWithADryRun() = runTest {
        val seen = mutableListOf<Seen>()
        val api = HousekeepingApi(fake(seen) { respond("""{"ok":true,"removed":0,"matched":12,"skipped_open":1}""", HttpStatusCode.OK, json) })

        val preview = assertIs<ApiResult.Success<PruneResult>>(api.prune(url, "work", 90, dryRun = true)).value

        assertEquals(12, preview.matched)
        assertEquals(1, preview.skippedOpen)
        assertTrue(seen.single().json()["dry_run"]!!.jsonPrimitive.boolean)
        assertEquals(90, seen.single().json()["older_than_days"]!!.jsonPrimitive.int)
    }

    @Test
    fun aPluginWantingNewRightsIsReportedNotRetried() = runTest {
        val seen = mutableListOf<Seen>()
        val api = PluginMarketApi(fake(seen) { respond("""{"ok":false,"consent_required":true}""", HttpStatusCode.OK, json) })

        val change = assertIs<ApiResult.Success<PluginChange>>(api.install(url, "kanban")).value

        assertTrue(change.consentRequired)
        assertEquals(1, seen.size)
        assertEquals("kanban", seen.single().json()["catalog_name"]?.jsonPrimitive?.content)
    }

    @Test
    fun aBlueprintIsMadeForTheChatsProfile() = runTest {
        val seen = mutableListOf<Seen>()
        val api = CronBlueprintsApi(fake(seen) { respond("""{"id":"j1","name":"Morning brief"}""", HttpStatusCode.OK, json) })

        val job = assertIs<ApiResult.Success<dev.hermeskotlin.core.cron.CronJob>>(api.instantiate(url, null, "morning", mapOf("time" to " 07:30 ", "topic" to ""))).value

        assertEquals("j1", job.id)
        assertEquals("profile=default", seen.single().query)
        val values = seen.single().json()["values"]!!.jsonObject
        assertEquals("07:30", values["time"]?.jsonPrimitive?.content)
        assertFalse("topic" in values)
    }

    @Test
    fun cancellingARunSaysWhetherOneWasGoing() = runTest {
        val seen = mutableListOf<Seen>()
        val api = CronBlueprintsApi(fake(seen) { respond("""{"cancelled":false,"job_id":"j1"}""", HttpStatusCode.OK, json) })

        val result = assertIs<ApiResult.Success<dev.hermeskotlin.core.cron.CronCancel>>(api.cancelRun(url, "j1", "work")).value

        assertFalse(result.cancelled)
        assertEquals("/api/cron/jobs/j1/cancel", seen.single().path)
        assertEquals(HttpMethod.Post, seen.single().method)
    }
}
