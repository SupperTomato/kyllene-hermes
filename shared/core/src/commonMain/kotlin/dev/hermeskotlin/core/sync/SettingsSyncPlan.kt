package dev.hermeskotlin.core.sync

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.DeviceLocal
import dev.hermeskotlin.core.settings.PhoneOnly
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * The settings file kept on the gateway: each synced setting's value, when it was last changed ([SyncEntry.at], epoch
 * ms on the device that changed it) and which install changed it. A key this version doesn't know is kept as it is.
 */
@Serializable
data class SettingsSyncDoc(
    val format: String = SETTINGS_SYNC_FORMAT,
    val version: Int = 1,
    val values: Map<String, SyncEntry> = emptyMap(),
)

@Serializable
data class SyncEntry(val v: JsonElement, val at: Long, val by: String = "")

/** What the file says it is; a file that says otherwise isn't read or written over. */
const val SETTINGS_SYNC_FORMAT = "kyllene-settings-sync"

/**
 * What this device knows of its own synced settings: when each last changed ([stamps]) and its value then ([last]), so
 * a change can be told from one that came in by sync. Until [joined], nothing here has been compared with the
 * gateway's file: the first sync takes the file's values over this device's.
 */
@Serializable
data class SettingsSyncLocal(
    val stamps: Map<String, Long> = emptyMap(),
    val last: Map<String, JsonElement> = emptyMap(),
    val joined: Boolean = false,
)

/** What one sync does: the values to take here, the entries to write to the file, and this device's new record. */
class SettingsSyncPlan(
    val apply: Map<String, JsonElement>,
    val push: Map<String, SyncEntry>,
    val local: SettingsSyncLocal,
) {
    /** The file as it's to be written: the gateway's, with this device's newer entries over it. */
    fun merged(remote: SettingsSyncDoc): SettingsSyncDoc = remote.copy(format = SETTINGS_SYNC_FORMAT, values = remote.values + push)
}

/**
 * Compares this device's synced settings ([mine], from [syncableSettings]) with the gateway's file [remote], setting
 * by setting, the later change winning (on a tie, the file's). A setting changed here since the last sync is stamped
 * [now]. On the first sync ([SettingsSyncLocal.joined] false) every setting here counts as older than the file's, so
 * a device that joins takes the settings already shared, and gives the file only those it lacks.
 */
fun planSettingsSync(now: Long, installId: String, mine: Map<String, JsonElement>, local: SettingsSyncLocal, remote: SettingsSyncDoc): SettingsSyncPlan {
    val stamps = local.stamps.toMutableMap()
    val last = local.last.toMutableMap()
    for ((key, value) in mine) {
        if (!local.joined) {
            stamps[key] = 0L
            last[key] = value
        } else if (last[key] != value) {
            stamps[key] = now
            last[key] = value
        }
    }
    val apply = LinkedHashMap<String, JsonElement>()
    val push = LinkedHashMap<String, SyncEntry>()
    for ((key, value) in mine) {
        val theirs = remote.values[key]
        val at = stamps[key] ?: 0L
        when {
            theirs == null -> push[key] = SyncEntry(value, at, installId)
            theirs.v == value -> Unit
            theirs.at >= at -> {
                apply[key] = theirs.v
                stamps[key] = theirs.at
                last[key] = theirs.v
            }
            else -> push[key] = SyncEntry(value, at, installId)
        }
    }
    return SettingsSyncPlan(apply, push, SettingsSyncLocal(stamps, last, joined = true))
}

/**
 * The settings that sync, by name, with their values here. Left out, always: the ones that belong to this device
 * ([DeviceLocal]) or only mean something on a phone ([PhoneOnly]); [NEVER_SYNCED] (App lock, the agent's access to
 * this phone, push, and the settings kept per gateway address); any whose name says it holds a secret (a token, a
 * password, a certificate, a header); and any whose value looks like one, or holds an address or an email.
 */
fun syncableSettings(settings: AppSettings): Map<String, JsonElement> =
    HermesJson.encodeToJsonElement(AppSettings.serializer(), settings).jsonObject
        .filterKeys { syncsByName(it) }
        .filterValues { !looksSecret(it) }

/** Whether the setting [name] may ever sync (whatever its value). */
fun syncsByName(name: String): Boolean =
    name in SYNC_FIELDS && name !in NEVER_SYNCED && !SECRET_NAME.containsMatchIn(name)

/**
 * [values] (some of [syncableSettings]' keys) laid over [current]: one that doesn't decode here (a newer version's
 * value) is skipped, and the rest still apply.
 */
fun applySynced(current: AppSettings, values: Map<String, JsonElement>): AppSettings {
    val mine = HermesJson.encodeToJsonElement(AppSettings.serializer(), current).jsonObject
    val wanted = values.filterKeys { syncsByName(it) }
    decode(JsonObject(mine + wanted))?.let { return it }
    var kept = mine
    for ((key, value) in wanted) {
        val candidate = JsonObject(kept + (key to value))
        if (decode(candidate) != null) kept = candidate
    }
    return decode(kept) ?: current
}

/** `showReasoning` as "Show reasoning": a setting's name as the preview lists it. */
fun syncSettingLabel(name: String): String {
    val words = name.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").lowercase()
    return words.replaceFirstChar { it.uppercase() }
}

private fun decode(json: JsonObject): AppSettings? = runCatching { LenientJson.decodeFromJsonElement(AppSettings.serializer(), json) }.getOrNull()

private val LenientJson = Json(HermesJson) { coerceInputValues = true }

private fun looksSecret(value: JsonElement): Boolean = when (value) {
    is JsonPrimitive -> value.isString && DiagnosticsLog.redact(value.content) != value.content
    is JsonArray -> value.any(::looksSecret)
    is JsonObject -> value.any { (k, v) -> DiagnosticsLog.redact(k) != k || looksSecret(v) }
}

/**
 * Settings that never sync, whatever they are marked: App lock (turning it on or off takes this device's own say),
 * the agent's access to this phone and push (they need this device's permissions and identity), the ntfy server (a
 * change gives the device a new push identity), and the settings kept by gateway address (an address may carry a
 * user and password).
 */
val NEVER_SYNCED: Set<String> = setOf(
    "appLock", "phoneTools", "phoneToolsOn", "pushAnywhere", "liveUpdates", "pushServer",
    "callTargets", "lastProjects", "assistantTargets", "mutedChats", "mutedProjects",
)

/** A name that says the setting holds a secret, for a setting added later without being marked. */
private val SECRET_NAME = Regex("(?i)(token|password|passwd|secret|credential|cert|cookie|header|api_?key|private|proxy|pin(s|ned)?$)")

/** The [AppSettings] fields that aren't [DeviceLocal] or [PhoneOnly]. */
@OptIn(ExperimentalSerializationApi::class)
private val SYNC_FIELDS: Set<String> = AppSettings.serializer().descriptor.let { descriptor ->
    (0 until descriptor.elementsCount)
        .filter { index -> descriptor.getElementAnnotations(index).none { it is DeviceLocal || it is PhoneOnly } }
        .map { descriptor.getElementName(it) }
        .toSet()
}
