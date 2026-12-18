package dev.hermeskotlin.android.messages4

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.phone.ChatTargets
import dev.hermeskotlin.android.phone.PhoneConfirmations
import dev.hermeskotlin.core.messages4.ForwardMode
import dev.hermeskotlin.core.messages4.Messages4NoticeFilter
import dev.hermeskotlin.core.messages4.Messages4Otp
import dev.hermeskotlin.core.messages4.Messages4Settings
import dev.hermeskotlin.core.messages4.MessagesRequest
import dev.hermeskotlin.core.messages4.WatchMatch
import dev.hermeskotlin.core.messages4.WatchRequest
import dev.hermeskotlin.core.messages4.WatchRule
import dev.hermeskotlin.core.messages4.WatchRules
import dev.hermeskotlin.core.messages4.forAgent
import dev.hermeskotlin.core.messages4.messages4TextForAgent
import dev.hermeskotlin.core.messages4.parseMessagesArgs
import dev.hermeskotlin.core.messages4.parseNoticesArgs
import dev.hermeskotlin.core.messages4.parseOtpRevealArgs
import dev.hermeskotlin.core.messages4.parseWatchArgs
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.context.GlobalContext
import java.time.Instant
import java.util.UUID

/**
 * The round-4 phone tools on Android (Tools3Runner calls this with one line): `phone_messages` (the phone's texts,
 * codes masked, facts only in privacy mode, and drafts the user sends), `phone_notifications` (recent notifications from
 * the apps the user picked, after the privacy filter), `phone_watch` (standing rules the phone checks) and
 * `phone_otp_reveal` (the newest code, asked every time). Reading asks first while its approval switch is on.
 */
internal class Messages4Tools(private val context: Context, private val confirmations: PhoneConfirmations) {
    private val koin get() = GlobalContext.get()
    private val settings get() = koin.get<SettingsStore>()

    private suspend fun own(): Messages4Settings = settings.messages4() ?: Messages4Settings()

    suspend fun run(tool: PhoneTool, args: JsonObject, session: String): JsonElement = when (tool) {
        PhoneTool.Messages -> messages(args)
        PhoneTool.Notifications -> notices(args)
        PhoneTool.Watch -> watch(args, session)
        PhoneTool.OtpReveal -> reveal(args)
        else -> throw PhoneToolException(PhoneToolsBridge.UNKNOWN_TOOL)
    }

    // ---- phone_messages ----

    private suspend fun messages(args: JsonObject): JsonObject {
        val own = own()
        val request = parseMessagesArgs(args, own.smsDays.coerceIn(1, 30))
        if (request is MessagesRequest.Draft) return draft(request)
        if (!granted(Manifest.permission.READ_SMS)) {
            throw PhoneToolException("Luna may not read the texts; the user can allow it in Settings › Phone tools › Texts.")
        }
        val (question, days, limit) = when (request) {
            is MessagesRequest.Search -> Triple(confirmations.text(R.string.m4_q_messages_search, request.query, request.days), request.days, request.limit)
            is MessagesRequest.Recent -> Triple(
                request.from?.let { from -> confirmations.text(R.string.m4_q_messages_from, from, request.days) }
                    ?: confirmations.text(R.string.m4_q_messages_recent, request.limit, request.days),
                request.days, request.limit,
            )
            is MessagesRequest.Draft -> error("drafted above")
        }
        confirmations.confirm(PhoneTool.Messages, question, confirmations.text(R.string.m4_q_messages_title)) { }
        val names = namesAllowed()
        val rows = withContext(Dispatchers.IO) { Messages4Sms.read(context, System.currentTimeMillis() - days * 86_400_000L, SCAN, names) }
        val wanted = rows.filter { row ->
            when (request) {
                is MessagesRequest.Search -> row.matches(request.query, body = true)
                is MessagesRequest.Recent -> request.from.let { from -> from == null || row.matches(from, body = false) }
                is MessagesRequest.Draft -> false
            }
        }.take(limit)
        return buildJsonObject {
            put("messages", JsonArray(wanted.map { it.forAgent(own.textPrivate, names) }))
            if (wanted.isEmpty()) put("note", "No texts like that in the last $days days.")
            if (own.textPrivate) put("privacy", "The user keeps message text from the model: each message has facts instead of its text.")
            put("searched_days", days)
            put("source", "SMS and MMS on the phone; chats in other apps (and most RCS chats) aren't here.")
        }
    }

    private suspend fun draft(request: MessagesRequest.Draft): JsonObject {
        val to = resolveNumber(request.to)
        val question = confirmations.text(R.string.m4_q_draft, to, request.text)
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", to, null)).putExtra("sms_body", request.text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) throw PhoneToolException("The phone has no messages app for the draft.")
        confirmations.confirm(PhoneTool.Messages, question, confirmations.text(R.string.m4_q_draft_title), needsActivity = true, always = true) { from -> from.startActivity(intent) }
        return buildJsonObject {
            put("drafted", true)
            put("to", to)
            put("note", "The messages app is open with the draft; the user reviews it and presses Send there. Luna never sends it.")
        }
    }

    /** A number as given, or the one number of the contact named, while the Contacts tool lets the agent look people up. */
    private fun resolveNumber(to: String): String {
        if (to.count { it.isDigit() } >= 3 && to.all { it.isDigit() || it in " +-()." }) return to
        if (!namesAllowed()) throw PhoneToolException("Give a number: Luna may only look up names while the Contacts tool is on.")
        val found = runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(to))
            context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                buildList { while (c.moveToNext() && size < 5) c.getString(0)?.let(::add) }
            }
        }.getOrNull().orEmpty().distinctBy { it.filter(Char::isDigit) }
        return found.singleOrNull() ?: throw PhoneToolException(
            if (found.isEmpty()) "No contact with a number matches that name; ask the user for the number." else "Several numbers match that name; ask the user which, then give the number.",
        )
    }

    private fun namesAllowed(): Boolean =
        PhoneTool.Contacts in settings.settings.value?.enabledPhoneTools().orEmpty() && granted(Manifest.permission.READ_CONTACTS)

    // ---- phone_notifications ----

    private suspend fun notices(args: JsonObject): JsonObject {
        val own = own()
        val request = parseNoticesArgs(args)
        if (!Messages4Listener.connected) throw PhoneToolException("Luna has no notification access; the user can allow it in Settings › Phone tools › Notifications.")
        if (own.readApps.isEmpty()) throw PhoneToolException("The user hasn't picked any app whose notifications the agent may read (Settings › Phone › Messages and notifications).")
        val question = confirmations.text(R.string.m4_q_notices, request.limit)
        confirmations.confirm(PhoneTool.Notifications, question, confirmations.text(R.string.m4_q_notices_title)) { }
        val since = System.currentTimeMillis() - request.minutes * 60_000L
        val all = koin.get<Messages4Events>().recentNotices().filter { it.at >= since }
        val passed = all.filter { Messages4NoticeFilter.drop(it, own.readApps, own.blockWords) == null }
        val asked = request.app?.let { a -> passed.filter { it.app.contains(a, true) || it.appLabel.contains(a, true) } } ?: passed
        val shown = asked.take(request.limit)
        return buildJsonObject {
            put("notifications", JsonArray(shown.map { it.forAgent(ForwardMode.Full, own.textPrivate) }))
            // Only how many: what they were stays on the phone.
            put("kept_back", all.size - passed.size)
            if (shown.isEmpty()) put("note", "No notifications from the apps the user picked in that time.")
            if (own.textPrivate) put("privacy", "The user keeps message text from the model: facts instead of text.")
        }
    }

    // ---- phone_watch ----

    private suspend fun watch(args: JsonObject, session: String): JsonObject {
        val own = own()
        val rules = koin.get<WatchRules>()
        rules.load()
        return when (val request = parseWatchArgs(args)) {
            WatchRequest.ListAll -> buildJsonObject { put("rules", rules.listJson()) }
            is WatchRequest.Remove -> buildJsonObject {
                put("removed", rules.remove(request.id))
                put("rules", rules.listJson())
            }
            WatchRequest.Check -> buildJsonObject {
                put("rules", rules.listJson())
                put("listening", Messages4Listener.connected)
                put("texts", granted(Manifest.permission.RECEIVE_SMS))
            }
            is WatchRequest.Add -> {
                if (request.kind == WatchRule.Kind.Sms && !granted(Manifest.permission.RECEIVE_SMS)) {
                    throw PhoneToolException("Luna may not receive texts; the user can allow it in Settings › Phone tools › Watch rules.")
                }
                if (request.kind == WatchRule.Kind.Notification && !Messages4Listener.connected) {
                    throw PhoneToolException("Luna has no notification access; the user can allow it in Settings › Phone tools › Watch rules.")
                }
                val target = if (request.tellAgent) koin.get<ChatTargets>().of(session) else null
                val rule = WatchRule(
                    id = "w" + UUID.randomUUID().toString().take(8),
                    kind = request.kind, app = request.app, from = request.from, contains = request.contains, percent = request.percent,
                    label = request.label, tellAgent = request.tellAgent && target != null,
                    gateway = target?.gateway, profile = target?.profile, chatId = target?.storedSessionId, chatTitle = target?.title,
                )
                confirmations.confirm(PhoneTool.Watch, confirmations.text(R.string.m4_q_watch, rule.describe()), confirmations.text(R.string.m4_q_watch_title)) { }
                val added = rules.add(rule)
                buildJsonObject {
                    put("added", added.toJson())
                    put(
                        "note",
                        when {
                            !request.tellAgent -> "A match alerts the user on the phone."
                            target == null -> "A match alerts the user on the phone; this chat isn't open or followed on the phone, so it can't be told."
                            !own.watchTellAgent -> "A match alerts the user on the phone. Telling you is off in the user's settings."
                            else -> "A match alerts the user on the phone and sends you who and when in this chat."
                        },
                    )
                }
            }
        }
    }

    // ---- phone_otp_reveal ----

    private suspend fun reveal(args: JsonObject): JsonObject {
        val own = own()
        val request = parseOtpRevealArgs(args)
        if (!own.otpReveal) throw PhoneToolException("The user hasn't allowed revealing codes (Settings › Phone › Messages and notifications).")
        val question = request.from?.let { from -> confirmations.text(R.string.m4_q_reveal_from, from, request.purpose) }
            ?: confirmations.text(R.string.m4_q_reveal, request.purpose)
        confirmations.confirm(PhoneTool.OtpReveal, question, confirmations.text(R.string.m4_q_reveal_title), always = true) { }
        val seen = koin.get<Messages4Events>().codes(request.minutes).map { Triple(it.code, it.from, it.at) }
        val texts = if (granted(Manifest.permission.READ_SMS)) withContext(Dispatchers.IO) {
            Messages4Sms.read(context, System.currentTimeMillis() - request.minutes * 60_000L, 50, false)
                .filter { it.incoming }
                .flatMap { row -> Messages4Otp.find(row.body).map { Triple(it, row.address, row.at) } }
        } else emptyList()
        val from = request.from
        val found = (seen + texts).filter { (_, who, _) -> from == null || who.contains(from, true) || WatchMatch.sms(WatchRule("x", WatchRule.Kind.Sms, from = from), who, null, "") }
            .maxByOrNull { it.third }
            ?: throw PhoneToolException("No one-time code arrived in the last ${request.minutes} minutes${if (from != null) " from $from" else ""}.")
        return buildJsonObject {
            put("code", found.first)
            put("from", found.second)
            put("at", Instant.ofEpochMilli(found.third).toString())
            put("note", "Use it only for what you told the user, and don't repeat it in the chat.")
        }
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        /** Texts looked through for one search: the newest this many in the days asked. */
        const val SCAN = 2000
    }
}

/** The phone's texts, read from Android's SMS and MMS store. */
internal object Messages4Sms {
    class Row(val id: String, val kind: String, val address: String, val name: String?, val body: String, val at: Long, val incoming: Boolean) {
        fun matches(query: String, body: Boolean): Boolean {
            val q = query.trim()
            if (name?.contains(q, true) == true || address.contains(q, true)) return true
            val digits = q.filter { it.isDigit() }
            if (digits.length >= 3 && address.filter { it.isDigit() }.contains(digits)) return true
            return body && this.body.contains(q, true)
        }

        fun forAgent(textPrivate: Boolean, names: Boolean): JsonObject = buildJsonObject {
            put("id", id)
            put("kind", kind)
            put(if (incoming) "from" else "to", address)
            if (names) name?.let { put("name", it) }
            put("at", Instant.ofEpochMilli(at).toString())
            put("direction", if (incoming) "in" else "out")
            val (text, facts) = messages4TextForAgent(body, address, textPrivate)
            if (facts != null) put("facts", facts) else put("text", text)
        }
    }

    fun read(context: Context, since: Long, max: Int, names: Boolean): List<Row> {
        val rows = ArrayList<Row>()
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
                "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext() && rows.size < max) {
                    val type = c.getInt(4)
                    if (type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
                    rows += Row("sms:" + c.getLong(0), "sms", c.getString(1).orEmpty(), null, c.getString(2).orEmpty(), c.getLong(3), type == Telephony.Sms.MESSAGE_TYPE_INBOX)
                }
            }
        }
        rows += mms(context, since, max / 4)
        val lookup = HashMap<String, String?>()
        fun name(address: String): String? = if (!names || address.isBlank()) null else lookup.getOrPut(address) {
            if (lookup.size > 200) return@getOrPut null
            runCatching {
                val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
                context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
        }
        return rows.sortedByDescending { it.at }.take(max).map { if (names) Row(it.id, it.kind, it.address, name(it.address), it.body, it.at, it.incoming) else it }
    }

    /** MMS with text, best effort: some phones' stores refuse these queries, and then there are none. */
    private fun mms(context: Context, since: Long, max: Int): List<Row> = runCatching {
        val out = ArrayList<Row>()
        context.contentResolver.query(
            Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX),
            // MMS dates are seconds.
            "${Telephony.Mms.DATE} >= ?", arrayOf((since / 1000).toString()), "${Telephony.Mms.DATE} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < max) {
                val id = c.getLong(0)
                val date = c.getLong(1).let { if (it < 100_000_000_000L) it * 1000 else it }
                val incoming = c.getInt(2) == Telephony.Mms.MESSAGE_BOX_INBOX
                val body = context.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("text", "ct"), "mid = ?", arrayOf(id.toString()), null)?.use { p ->
                    buildString { while (p.moveToNext()) if (p.getString(1) == "text/plain") append(p.getString(0).orEmpty()) }
                }.orEmpty()
                val address = context.contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"), null, null, null)?.use { a ->
                    // 137 is the sender, 151 a recipient.
                    var found: String? = null
                    while (a.moveToNext() && found == null) if (a.getInt(1) == (if (incoming) 137 else 151)) found = a.getString(0)
                    found
                }.orEmpty()
                if (body.isNotBlank()) out += Row("mms:$id", "mms", address, null, body, date, incoming)
            }
        }
        out
    }.getOrDefault(emptyList())
}
