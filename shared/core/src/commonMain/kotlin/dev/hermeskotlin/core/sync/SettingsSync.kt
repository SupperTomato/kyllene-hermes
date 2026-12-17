package dev.hermeskotlin.core.sync

import dev.hermeskotlin.core.backup.BackupInstall
import dev.hermeskotlin.core.chat.AttachmentUploadException
import dev.hermeskotlin.core.chat.AttachmentUploads
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Where settings sync stands, for its row in Settings. */
enum class SettingsSyncPhase {
    /** Turned off on this device. */
    Off,

    /** A change here waits to be sent (a moment after the last change, or once the gateway is back). */
    Pending,
    Syncing,
    Synced,

    /** The gateway couldn't be reached: changes are kept here and sent later. */
    Offline,

    /** The gateway turned the file down, or what's there isn't a settings file: nothing was written over it. */
    Refused,

    /** The gateway (or a proxy in front of it) doesn't offer its files, where the settings are kept. */
    Unsupported,
}

data class SettingsSyncStatus(val phase: SettingsSyncPhase = SettingsSyncPhase.Off, val atMillis: Long? = null, val detail: String? = null)

/** What reading or writing the gateway's settings file came to. */
sealed interface SyncIo<out T> {
    data class Ok<T>(val value: T) : SyncIo<T>
    data class Failed(val phase: SettingsSyncPhase, val detail: String? = null) : SyncIo<Nothing>
}

/** The gateway's settings file. */
interface SettingsSyncRemote {
    /** The file; an empty one when there's none yet. */
    suspend fun read(gateway: GatewayUrl): SyncIo<SettingsSyncDoc>
    suspend fun write(gateway: GatewayUrl, doc: SettingsSyncDoc): SyncIo<Unit>
}

/**
 * App settings shared by every device signed in to the same gateway, while [AppSettings.settingsSync] is on here
 * (off by default). They're kept in one file on the gateway, `.kyllene-sync/settings.json` under its managed files'
 * default folder (see [GatewayFilesSyncRemote]); each setting goes with the time it was last changed, and the later
 * change wins, setting by setting. What syncs is [syncableSettings]: never a secret (sign-ins, tokens, passwords and
 * certificates aren't in the settings at all, and a setting that looks like one is left out) and never this device's
 * own settings.
 *
 * It syncs when a gateway is connected, a moment after each change here, and every [pollMillis] while connected.
 */
@OptIn(FlowPreview::class)
class SettingsSync(
    private val settings: SettingsStore,
    private val remote: SettingsSyncRemote,
    private val store: KeyValueStore,
    private val installId: suspend () -> String,
    /** The gateway the app is connected to now; null while none is. */
    private val connectedGateway: Flow<GatewayUrl?>,
    private val clock: () -> Long = { getTimeMillis() },
    private val debounceMillis: Long = 3_000,
    private val pollMillis: Long = 5 * 60_000,
) {
    private val _status = MutableStateFlow(SettingsSyncStatus())
    val status: StateFlow<SettingsSyncStatus> = _status.asStateFlow()

    private val lock = Mutex()
    private var job: Job? = null

    /** The names of the settings that would sync from this device now, for the user to see before turning it on. */
    fun preview(current: AppSettings): List<String> = syncableSettings(current).keys.sorted()

    /** Follows the setting and the connection from now on in [scope]. */
    fun start(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch {
            val enabled = settings.settings.filterNotNull().map { it.settingsSync }.distinctUntilChanged()
            combine(enabled, connectedGateway.distinctUntilChanged(), ::Pair).collectLatest { (on, gateway) ->
                if (!on) {
                    _status.value = SettingsSyncStatus(SettingsSyncPhase.Off)
                    // Turned off, this device starts over when it's turned on again: it takes what's shared then.
                    lock.withLock { store.remove(LOCAL_KEY) }
                    return@collectLatest
                }
                if (gateway == null) {
                    // Changes made meanwhile are kept here and go once it's back, as changes made then.
                    _status.value = _status.value.copy(phase = SettingsSyncPhase.Offline, detail = null)
                    return@collectLatest
                }
                syncNow(gateway)
                launch {
                    while (true) {
                        delay(pollMillis)
                        syncNow(gateway)
                    }
                }
                var last = settings.settings.value?.let(::syncableSettings)
                settings.settings.filterNotNull().map(::syncableSettings).distinctUntilChanged().collectLatest { now ->
                    if (now == last) return@collectLatest
                    _status.value = _status.value.copy(phase = SettingsSyncPhase.Pending)
                    delay(debounceMillis)
                    syncNow(gateway)
                    last = settings.settings.value?.let(::syncableSettings)
                }
            }
        }
    }

    /** One sync with [gateway] now: read its file, take what's newer there, write what's newer here. */
    suspend fun syncNow(gateway: GatewayUrl): SettingsSyncStatus = lock.withLock {
        val current = settings.settings.filterNotNull().first()
        if (!current.settingsSync) return@withLock SettingsSyncStatus(SettingsSyncPhase.Off).also { _status.value = it }
        _status.value = _status.value.copy(phase = SettingsSyncPhase.Syncing)
        val result = try {
            sync(gateway, current)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SettingsSyncStatus(SettingsSyncPhase.Offline, detail = e.message)
        }
        _status.value = result
        result
    }

    private suspend fun sync(gateway: GatewayUrl, current: AppSettings): SettingsSyncStatus {
        val doc = when (val read = remote.read(gateway)) {
            is SyncIo.Ok -> read.value
            is SyncIo.Failed -> return SettingsSyncStatus(read.phase, detail = read.detail)
        }
        if (doc.format != SETTINGS_SYNC_FORMAT) return SettingsSyncStatus(SettingsSyncPhase.Refused)
        val local = store.get(LOCAL_KEY)?.let { runCatching { HermesJson.decodeFromString(SettingsSyncLocal.serializer(), it) }.getOrNull() }
            ?: SettingsSyncLocal()
        val plan = planSettingsSync(clock(), installId(), syncableSettings(current), local, doc)
        if (plan.apply.isNotEmpty()) settings.update { applySynced(it, plan.apply) }
        if (plan.push.isNotEmpty()) {
            when (val written = remote.write(gateway, plan.merged(doc))) {
                is SyncIo.Ok -> Unit
                is SyncIo.Failed -> {
                    // What came in is kept, and so is what's waiting to go: next time it's tried again.
                    store.put(LOCAL_KEY, HermesJson.encodeToString(SettingsSyncLocal.serializer(), plan.local))
                    return SettingsSyncStatus(written.phase, detail = written.detail)
                }
            }
        }
        store.put(LOCAL_KEY, HermesJson.encodeToString(SettingsSyncLocal.serializer(), plan.local))
        return SettingsSyncStatus(SettingsSyncPhase.Synced, atMillis = clock())
    }

    private companion object {
        const val LOCAL_KEY = "settings_sync.local.v1"
    }
}

/** The app's [SettingsSync]: the gateway's files over the gateway's own client, while [connection] is connected. */
fun gatewaySettingsSync(
    settings: SettingsStore,
    client: HttpClient,
    sessions: SessionsApi,
    store: KeyValueStore,
    install: BackupInstall,
    connection: GatewayConnection,
): SettingsSync = SettingsSync(
    settings, GatewayFilesSyncRemote(client, sessions.uploads), store, install::id,
    connection.state.map { (it as? ConnectionState.Connected)?.gateway },
)

/**
 * The settings file on a gateway: `.kyllene-sync/settings.json` under its managed files' default folder ([uploads]
 * finds it, as for backups), read by `GET /api/files/download` and written whole by `POST /api/files/upload-stream`
 * (`hermes_cli/web_routers/files.py`), which makes the folder when it's missing.
 */
class GatewayFilesSyncRemote(private val client: HttpClient, private val uploads: AttachmentUploads) : SettingsSyncRemote {

    override suspend fun read(gateway: GatewayUrl): SyncIo<SettingsSyncDoc> {
        val path = when (val found = file(gateway)) {
            is SyncIo.Ok -> found.value
            is SyncIo.Failed -> return found
        }
        return when (val result = apiCall { client.get(gateway.resolve("api/files/download")) { parameter("path", path) } }) {
            is ApiResult.Success -> {
                val text = result.value.bodyAsText()
                val json = runCatching { HermesJson.parseToJsonElement(text).jsonObject }.getOrNull()
                    ?: return SyncIo.Failed(SettingsSyncPhase.Refused)
                // A file there that isn't a settings file (no format, or another) is left alone.
                if ((json["format"] as? JsonPrimitive)?.content != SETTINGS_SYNC_FORMAT) return SyncIo.Failed(SettingsSyncPhase.Refused)
                runCatching { HermesJson.decodeFromJsonElement(SettingsSyncDoc.serializer(), json) }.getOrNull()
                    ?.let { SyncIo.Ok(it) }
                    ?: SyncIo.Failed(SettingsSyncPhase.Refused)
            }
            // Nothing synced to this gateway yet.
            is ApiResult.Failed -> if (result.status == 404) SyncIo.Ok(SettingsSyncDoc()) else SyncIo.Failed(SettingsSyncPhase.Refused, result.message)
            is ApiResult.Unavailable -> SyncIo.Failed(SettingsSyncPhase.Offline, result.message)
            else -> SyncIo.Failed(SettingsSyncPhase.Offline)
        }
    }

    override suspend fun write(gateway: GatewayUrl, doc: SettingsSyncDoc): SyncIo<Unit> {
        val path = when (val found = file(gateway)) {
            is SyncIo.Ok -> found.value
            is SyncIo.Failed -> return found
        }
        val bytes = HermesJson.encodeToString(SettingsSyncDoc.serializer(), doc).encodeToByteArray()
        val form = MultiPartFormDataContent(formData {
            append("path", path)
            append("overwrite", "true")
            append("file", bytes, Headers.build {
                append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                append(HttpHeaders.ContentDisposition, "filename=\"$FILE\"")
            })
        })
        return when (val result = apiCall { client.post(gateway.resolve("api/files/upload-stream")) { setBody(form) } }) {
            is ApiResult.Success -> {
                // A page from something in front of the gateway isn't the gateway's answer.
                val ok = runCatching { HermesJson.parseToJsonElement(result.value.bodyAsText()) is JsonObject }.getOrDefault(false)
                if (ok) SyncIo.Ok(Unit) else SyncIo.Failed(SettingsSyncPhase.Unsupported)
            }
            is ApiResult.Failed -> SyncIo.Failed(SettingsSyncPhase.Refused, result.message)
            is ApiResult.Unavailable -> SyncIo.Failed(SettingsSyncPhase.Offline, result.message)
            else -> SyncIo.Failed(SettingsSyncPhase.Offline)
        }
    }

    private suspend fun file(gateway: GatewayUrl): SyncIo<String> {
        val home = try {
            uploads.home(gateway)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AttachmentUploadException) {
            return SyncIo.Failed(if (e.notForwarded) SettingsSyncPhase.Unsupported else SettingsSyncPhase.Offline, e.message)
        } catch (e: Exception) {
            return SyncIo.Failed(SettingsSyncPhase.Offline, e.message)
        }
        // A Windows gateway gives its home with backslashes.
        val separator = if ('/' !in home && '\\' in home) "\\" else "/"
        return SyncIo.Ok(home.trimEnd('/', '\\') + separator + FOLDER + separator + FILE)
    }

    companion object {
        const val FOLDER = ".kyllene-sync"
        const val FILE = "settings.json"
    }
}
