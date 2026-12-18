package dev.hermeskotlin.android.messages4

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.push.PushApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.core.Koin

/**
 * The texts kept on the gateway ([161]'s kept history, after the MessagesTool sync of an upstream fork at b4a588234, MIT): while the
 * Texts tool is on and the user chose a number of days to keep, the phone sends its recent texts in bounded batches to
 * herald-push's expiring copy (40 a batch, at most 400 a pass, every 30 minutes at most, a 5-minute overlap; the mark
 * moves only after a batch landed), so the agent can search them while the phone is away. Codes are masked first, and
 * in privacy mode only facts go. Without the herald-push patch nothing is sent and nothing changes.
 */
internal class Messages4History(private val context: Context, private val koin: Koin) {
    suspend fun syncIfDue() {
        val s = koin.get<SettingsStore>().settings.value ?: return
        val own = s.messages4
        if (own.smsKeepDays <= 0 || PhoneTool.Messages !in s.enabledPhoneTools()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return
        val store = koin.get<KeyValueStore>()
        val gateway = koin.get<GatewayRepository>().current()?.gatewayUrl?.value ?: return
        val now = System.currentTimeMillis()
        val last = store.get(KEY_RUN + gateway)?.toLongOrNull() ?: 0
        if (now - last < EVERY_MS) return
        store.put(KEY_RUN + gateway, now.toString())
        // The phone-tools identity PhoneToolsBridge keeps: {"id": ..., "key": ...}.
        val me = store.get(KEY_IDENTITY)?.let { raw -> runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() } ?: return
        val id = me["id"]?.jsonPrimitive?.contentOrNull ?: return
        val key = me["key"]?.jsonPrimitive?.contentOrNull ?: return
        val floor = now - own.smsKeepDays * 86_400_000L
        val mark = store.get(KEY_MARK + gateway)?.toLongOrNull() ?: 0
        val since = maxOf(floor, mark - OVERLAP_MS)
        val rows = withContext(Dispatchers.IO) { Messages4Sms.read(context, since, MAX_PASS, false) }.sortedBy { it.at }
        val api = koin.get<PushApi>()
        for (batch in rows.chunked(BATCH)) {
            val ok = api.phoneSync(id, key, own.smsKeepDays, JsonArray(batch.map { it.forAgent(own.textPrivate, false) }))
            if (ok != true) return
            store.put(KEY_MARK + gateway, batch.last().at.toString())
        }
    }

    private companion object {
        const val KEY_IDENTITY = "phone.identity"
        const val KEY_MARK = "messages4.history_mark."
        const val KEY_RUN = "messages4.history_run."
        const val EVERY_MS = 30 * 60_000L
        const val OVERLAP_MS = 5 * 60_000L
        const val MAX_PASS = 400
        const val BATCH = 40
    }
}
