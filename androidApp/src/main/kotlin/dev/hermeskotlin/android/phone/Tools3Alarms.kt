package dev.hermeskotlin.android.phone

import dev.hermeskotlin.core.phone.tools3.Tools3KeptAlarm
import android.content.Context
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.ConnectorUnavailable
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.context.GlobalContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The Alarms tool's side for alarms Kyllene keeps ([Tools3AlarmBook]): setting one after the same question as the
 * clock app's, listing them, and cancelling one, which asks every time (it changes something that's there). Used by
 * `phone_alarm` and by the connector's `alarms.*` and `timers.start`. [profile] is the agent's on the connector path:
 * each agent sees and cancels only its own there; on herald-push the gateway doesn't say, so every one is listed.
 */
internal class Tools3Alarms(private val context: Context, private val confirmations: PhoneConfirmations) {

    private val book: Tools3AlarmBook? get() = GlobalContext.getOrNull()?.getOrNull()

    /** Whether alarms go to Kyllene's own book (the user's choice under Alarms) rather than the clock app. */
    fun inApp(): Boolean =
        GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.phoneTools3?.alarmsInApp == true && book != null

    private fun kept(): Tools3AlarmBook = book ?: throw PhoneToolException("Kyllene can't keep alarms right now.")

    suspend fun setClock(hour: Int, minute: Int, days: List<String>, label: String?, profile: String?, question: String): JsonObject {
        val book = ready()
        confirmations.confirm(PhoneTool.Alarms, question) { }
        return answer(book.addClock(hour, minute, days, label, profile))
    }

    suspend fun setAt(atMillis: Long, label: String?, profile: String?, question: String): JsonObject {
        val book = ready()
        confirmations.confirm(PhoneTool.Alarms, question) { }
        return answer(book.addAt(atMillis, label, profile))
    }

    suspend fun setTimer(seconds: Int, label: String?, profile: String?, question: String): JsonObject {
        val book = ready()
        confirmations.confirm(PhoneTool.Alarms, question) { }
        return answer(book.addTimer(seconds, label, profile))
    }

    /** The alarms and timers Kyllene keeps (for [profile] when given), soonest first. */
    suspend fun list(profile: String?): JsonObject {
        val alarms = book?.list(profile).orEmpty()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        return buildJsonObject {
            put("alarms", JsonArray(alarms.map { Tools3AlarmBook.wire(it, now, zone) }))
            if (!inApp()) put("note", "Kyllene isn't set to keep alarms: ones set in the clock app can't be listed or cancelled by Kyllene.")
        }
    }

    /** Cancels [id] after the user's Allow (every time). */
    suspend fun cancel(id: String?, profile: String?): JsonObject {
        val wanted = id?.trim()?.takeIf { it.isNotEmpty() } ?: throw PhoneToolException("id is the alarm's id, from the list.")
        val book = kept()
        val alarm = book.list(profile).firstOrNull { it.id == wanted } ?: throw PhoneToolException(Tools3AlarmBook.NOT_FOUND)
        confirmations.confirm(PhoneTool.Alarms, confirmations.text(R.string.pt3_alarm_cancel_question, describe(alarm)), always = true) { }
        val gone = book.cancel(wanted, profile) ?: throw PhoneToolException(Tools3AlarmBook.NOT_FOUND)
        return buildJsonObject {
            put("cancelled", gone.id)
            put("kind", gone.kind)
            gone.label?.let { put("label", it) }
        }
    }

    // The connector's operations (ConnectorOperations): unavailable as before while Kyllene doesn't keep alarms.

    suspend fun connectorList(profile: String): JsonObject {
        if (!inApp() && book?.list(profile).isNullOrEmpty()) throw ConnectorUnavailable(CLOCK_APP)
        return list(profile)
    }

    suspend fun connectorCancel(arguments: JsonObject, profile: String): JsonObject {
        if (!inApp() && book?.list(profile).isNullOrEmpty()) throw ConnectorUnavailable(CLOCK_APP)
        return cancel((arguments["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content, profile)
    }

    private fun ready(): Tools3AlarmBook {
        val book = kept()
        if (!AndroidTools3AlarmRinger(context).canSchedule()) throw PhoneToolException(Tools3AlarmBook.NOT_ALLOWED)
        return book
    }

    private fun answer(alarm: Tools3KeptAlarm): JsonObject = JsonObject(
        Tools3AlarmBook.wire(alarm, System.currentTimeMillis(), ZoneId.systemDefault()) +
            ("note" to JsonPrimitive("Kyllene keeps it and rings it; the agent can list and cancel it by its id.")),
    )

    /** The alarm for the question: its name and when it rings. */
    private fun describe(alarm: Tools3KeptAlarm): String {
        val name = alarm.label ?: confirmations.text(if (alarm.kind == Tools3AlarmBook.KIND_TIMER) R.string.pt3_alarm_timer else R.string.pt3_alarm_alarm)
        val at = Tools3AlarmBook.nextRing(alarm, System.currentTimeMillis(), ZoneId.systemDefault()) ?: return name
        val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(at))
        return "$name · $time"
    }

    companion object {
        const val CLOCK_APP =
            "Alarms and timers live in the phone's clock app, which Android doesn't let other apps list or cancel; the user can do it there."
    }
}
