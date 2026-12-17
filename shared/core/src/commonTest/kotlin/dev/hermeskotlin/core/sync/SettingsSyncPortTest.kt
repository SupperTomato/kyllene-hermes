package dev.hermeskotlin.core.sync

import dev.hermeskotlin.core.chat.AttachmentUploads
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.CallTarget
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SettingsSyncPortTest {

    private val gateway = GatewayUrl.parseOrNull("https://gateway.test")!!

    @Test
    fun nothingSecretOrThisDevicesOwnIsEverSynced() {
        val settings = AppSettings(
            language = "de", zoom = 150, crashCollector = "https://collector.test", settingsSync = true,
            dictationLanguage = "de-DE", appLock = true, phoneTools = true, pushServer = "https://ntfy.test",
            callTargets = mapOf("https://user:pw@gateway.test" to CallTarget(label = "x")),
            startInstruction = "my token=abc123 is here", theme = ThemeMode.Dark,
        )
        val synced = syncableSettings(settings)
        for (key in listOf("language", "zoom", "crashCollector", "settingsSync", "dictationLanguage", "appLock", "phoneTools",
            "pushServer", "callTargets", "lastProjects", "mutedChats", "dockBadge", "primarySelection", "updateWifiOnly")) {
            assertFalse(key in synced, "$key synced")
        }
        // A value that looks like a secret stays here too.
        assertFalse("startInstruction" in synced)
        assertEquals(JsonPrimitive("Dark"), synced["theme"])
        assertTrue("updateChannel" in synced && "whatsNew" in synced && "showReasoning" in synced)
        assertFalse(syncsByName("gatewayToken"))
        assertFalse(syncsByName("proxyPassword"))
        assertFalse(syncsByName("pinnedCerts"))
        assertEquals("Show reasoning", syncSettingLabel("showReasoning"))
    }

    @Test
    fun aJoiningDeviceTakesWhatIsSharedAndGivesWhatIsMissing() {
        val mine = syncableSettings(AppSettings(theme = ThemeMode.Light, glow = false))
        val remote = SettingsSyncDoc(values = mapOf("theme" to SyncEntry(JsonPrimitive("Dark"), at = 5, by = "other")))
        val plan = planSettingsSync(now = 100, installId = "me", mine = mine, local = SettingsSyncLocal(), remote = remote)
        assertEquals(mapOf("theme" to JsonPrimitive("Dark")), plan.apply)
        assertEquals(JsonPrimitive(false), plan.push.getValue("glow").v)
        assertEquals("me", plan.push.getValue("glow").by)
        assertFalse("theme" in plan.push)
        assertTrue(plan.local.joined)
    }

    @Test
    fun theLaterChangeWinsSettingBySetting() {
        val before = syncableSettings(AppSettings())
        val joined = planSettingsSync(10, "me", before, SettingsSyncLocal(), SettingsSyncDoc()).local
        // Here: glow changed at 200. There: theme changed at 150, and glow at 120.
        val mine = syncableSettings(AppSettings(glow = false))
        val remote = SettingsSyncDoc(
            values = before.mapValues { SyncEntry(it.value, 0) } +
                mapOf("theme" to SyncEntry(JsonPrimitive("Dark"), 150, "b"), "glow" to SyncEntry(JsonPrimitive(true), 120, "b")),
        )
        val plan = planSettingsSync(200, "me", mine, joined, remote)
        assertEquals(mapOf("theme" to JsonPrimitive("Dark")), plan.apply)
        assertEquals(setOf("glow"), plan.push.keys)
        assertEquals(200, plan.push.getValue("glow").at)
        // And a key only a newer version knows stays in the file.
        val withUnknown = remote.copy(values = remote.values + ("fromTheFuture" to SyncEntry(JsonPrimitive(1), 1)))
        assertTrue("fromTheFuture" in planSettingsSync(200, "me", mine, joined, withUnknown).merged(withUnknown).values)
    }

    @Test
    fun aValueThisVersionCannotReadCostsOnlyThatSetting() {
        val applied = applySynced(AppSettings(), mapOf("theme" to JsonPrimitive("Dark"), "textSize" to JsonPrimitive(12), "zoom" to JsonPrimitive(300)))
        assertEquals(ThemeMode.Dark, applied.theme)
        // zoom is this device's own: never taken from the file.
        assertEquals(100, applied.zoom)
    }

    private class FakeRemote(var doc: SettingsSyncDoc = SettingsSyncDoc(), var fail: SyncIo.Failed? = null) : SettingsSyncRemote {
        val writes = mutableListOf<SettingsSyncDoc>()
        override suspend fun read(gateway: GatewayUrl): SyncIo<SettingsSyncDoc> = fail ?: SyncIo.Ok(doc)
        override suspend fun write(gateway: GatewayUrl, doc: SettingsSyncDoc): SyncIo<Unit> {
            fail?.let { return it }
            writes += doc
            this.doc = doc
            return SyncIo.Ok(Unit)
        }
    }

    @Test
    fun syncingTakesTheGatewaysSettingsAndWritesNothingWhileOff() = runTest {
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.filterNotNull().first()
        val remote = FakeRemote(SettingsSyncDoc(values = mapOf("glow" to SyncEntry(JsonPrimitive(false), 50, "other"))))
        var now = 1_000L
        val sync = SettingsSync(settings, remote, InMemoryKeyValueStore(), { "me" }, MutableStateFlow(gateway), clock = { now })

        assertEquals(SettingsSyncPhase.Off, sync.syncNow(gateway).phase)
        assertTrue(remote.writes.isEmpty())

        settings.update { it.copy(settingsSync = true) }
        val status = sync.syncNow(gateway)
        assertEquals(SettingsSyncPhase.Synced, status.phase)
        assertFalse(settings.settings.value!!.glow)
        // What the file lacked went up; the device's own settings didn't.
        val written = remote.writes.single().values
        assertTrue("theme" in written)
        assertFalse("settingsSync" in written || "zoom" in written)

        // A change here is stamped and sent; one that came in isn't sent back.
        now = 2_000L
        settings.update { it.copy(theme = ThemeMode.Dark) }
        sync.syncNow(gateway)
        assertEquals(2, remote.writes.size)
        assertEquals(SyncEntry(JsonPrimitive("Dark"), 2_000L, "me"), remote.doc.values["theme"])
        assertEquals(50L, remote.doc.values.getValue("glow").at)
        sync.syncNow(gateway)
        assertEquals(2, remote.writes.size)
    }

    @Test
    fun anUnreachableOrRefusingGatewayKeepsTheChangeForLater() = runTest {
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.filterNotNull().first()
        settings.update { it.copy(settingsSync = true) }
        val remote = FakeRemote(fail = SyncIo.Failed(SettingsSyncPhase.Offline))
        val sync = SettingsSync(settings, remote, InMemoryKeyValueStore(), { "me" }, MutableStateFlow(gateway))
        assertEquals(SettingsSyncPhase.Offline, sync.syncNow(gateway).phase)
        remote.fail = null
        remote.doc = SettingsSyncDoc(format = "something-else")
        assertEquals(SettingsSyncPhase.Refused, sync.syncNow(gateway).phase)
        assertTrue(remote.writes.isEmpty())
        remote.doc = SettingsSyncDoc()
        assertEquals(SettingsSyncPhase.Synced, sync.syncNow(gateway).phase)
        assertEquals(1, remote.writes.size)
    }

    @Test
    fun theFileLivesBesideTheBackupsAndIsWrittenWhole() = runTest {
        val uploaded = mutableListOf<String>()
        var stored: String? = null
        val client = createHttpClient(MockEngine { request ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when {
                request.url.encodedPath == "/api/files" && request.method == HttpMethod.Get && request.url.parameters["path"] == null ->
                    respond("""{"path":"/home/tester","parent":null,"entries":[]}""", HttpStatusCode.OK, json)
                request.url.encodedPath == "/api/files/download" -> {
                    assertEquals("/home/tester/.kyllene-sync/settings.json", request.url.parameters["path"])
                    stored?.let { respond(it, HttpStatusCode.OK, json) } ?: respond("""{"detail":"File not found"}""", HttpStatusCode.NotFound, json)
                }
                request.url.encodedPath == "/api/files/upload-stream" -> {
                    val body = request.body.toByteArray().decodeToString()
                    uploaded += body
                    stored = body.substringAfter("{\"format\"").let { "{\"format\"" + it.substringBefore("\r\n--") }
                    respond("""{"path":"/home/tester/.kyllene-sync/settings.json"}""", HttpStatusCode.OK, json)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        })
        val remote = GatewayFilesSyncRemote(client, AttachmentUploads(client))
        val empty = remote.read(gateway)
        assertIs<SyncIo.Ok<SettingsSyncDoc>>(empty)
        assertTrue(empty.value.values.isEmpty())
        val doc = SettingsSyncDoc(values = mapOf("theme" to SyncEntry(JsonPrimitive("Dark"), 5, "me")))
        assertIs<SyncIo.Ok<Unit>>(remote.write(gateway, doc))
        val body = uploaded.single()
        assertTrue("name=\"overwrite\"" in body && "true" in body)
        assertTrue("/home/tester/.kyllene-sync/settings.json" in body)
        assertEquals(doc, (remote.read(gateway) as SyncIo.Ok).value)
        assertEquals(HermesJson.encodeToString(SettingsSyncDoc.serializer(), doc), stored)
    }
}
