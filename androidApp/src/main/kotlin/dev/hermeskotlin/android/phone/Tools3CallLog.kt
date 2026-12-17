package dev.hermeskotlin.android.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.tools3.PhoneCallLogRequest
import dev.hermeskotlin.core.phone.tools3.callMatches
import dev.hermeskotlin.core.phone.tools3.parseCallLogArgs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * `phone_call_log`: the phone's recent calls (missed, incoming, outgoing, rejected), each with the number, the contact's
 * name when the phone knows it, when and how long, so "who called me?" can be answered. Asked first while the tool's
 * approval is on (it is by default), and the chat's phone-data guard turns on. Needs the call-log permission, asked for
 * when the tool is turned on. Behaviour after Phone-Senses' phone_calls (termux-call-log, MIT).
 */
internal class Tools3CallLog(private val context: Context, private val confirmations: PhoneConfirmations) {

    suspend fun run(args: JsonObject): JsonObject {
        val request = parseCallLogArgs(args)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            throw PhoneToolException("Kyllene may not read the call log; the user can allow it in Settings › Phone tools › Call log.")
        }
        val question = confirmations.text(R.string.pt3_calllog_question, request.limit, (request.hours + 23) / 24)
        confirmations.confirm(PhoneTool.CallLog, question, confirmations.text(R.string.pt3_calllog_title)) { }
        val calls = withContext(Dispatchers.IO) { query(request) }
        return buildJsonObject {
            put("calls", JsonArray(calls))
            if (calls.isEmpty()) put("note", "No calls like that in the time asked.")
        }
    }

    private fun query(request: PhoneCallLogRequest): List<JsonObject> {
        val since = System.currentTimeMillis() - request.hours * 3_600_000L
        val columns = arrayOf(CallLog.Calls.TYPE, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE, CallLog.Calls.DURATION)
        val types = when (request.type) {
            PhoneCallLogRequest.Type.All -> null
            PhoneCallLogRequest.Type.Missed -> CallLog.Calls.MISSED_TYPE
            PhoneCallLogRequest.Type.Incoming -> CallLog.Calls.INCOMING_TYPE
            PhoneCallLogRequest.Type.Outgoing -> CallLog.Calls.OUTGOING_TYPE
            PhoneCallLogRequest.Type.Rejected -> CallLog.Calls.REJECTED_TYPE
        }
        val selection = "${CallLog.Calls.DATE} >= ?" + if (types != null) " AND ${CallLog.Calls.TYPE} = ?" else ""
        val selectionArgs = listOfNotNull(since.toString(), types?.toString()).toTypedArray()
        val out = mutableListOf<JsonObject>()
        val wanted = request.query
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, columns, selection, selectionArgs, "${CallLog.Calls.DATE} DESC")?.use { c ->
            while (c.moveToNext() && out.size < request.limit) {
                val number = c.getString(1)?.takeIf { it.isNotBlank() }
                val name = c.getString(2)?.takeIf { it.isNotBlank() }
                if (wanted != null && !callMatches(wanted, number, name)) continue
                out += buildJsonObject {
                    put("type", typeName(c.getInt(0)))
                    put("number", number ?: "private")
                    name?.let { put("name", it) }
                    put("at", Instant.ofEpochMilli(c.getLong(3)).toString())
                    put("duration_seconds", c.getLong(4))
                }
            }
        }
        return out
    }

    private fun typeName(type: Int): String = when (type) {
        CallLog.Calls.INCOMING_TYPE -> "incoming"
        CallLog.Calls.OUTGOING_TYPE -> "outgoing"
        CallLog.Calls.MISSED_TYPE -> "missed"
        CallLog.Calls.REJECTED_TYPE -> "rejected"
        CallLog.Calls.BLOCKED_TYPE -> "blocked"
        CallLog.Calls.VOICEMAIL_TYPE -> "voicemail"
        else -> "other"
    }
}
