package dev.hermeskotlin.android.phone

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phone.tools3.PhoneComposeRequest
import dev.hermeskotlin.core.phone.tools3.PhoneComposeRequest.Kind
import dev.hermeskotlin.core.phone.tools3.PhoneSmsOutcome
import dev.hermeskotlin.core.phone.tools3.parseComposeArgs
import dev.hermeskotlin.core.phone.tools3.smsOutcome
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.context.GlobalContext
import java.util.UUID

/**
 * `phone_compose`: a call, a text or an email. By default it only fills in the dialer, the messages app or the mail app
 * for the user to press Call or Send. Placing the call or sending the text itself is a switch of its own under the tool,
 * off by default (with its Android permission asked for then); email never sends by itself. Every use asks first,
 * showing the recipient and the whole text; no timed approval covers it. A name is looked up in the contacts: one match
 * goes ahead, several come back as choices and nothing happens. A direct text waits a little for the radio's report on
 * each part, so the agent hears sent, failed or unconfirmed. After hermes-companion's DeviceActions (MIT), Phone-Senses'
 * phone_call (MIT) and hermes-android's sendSms with its per-call sent reports (MIT).
 */
internal class Tools3Compose(private val context: Context, private val confirmations: PhoneConfirmations) {

    private val contacts = ContactsTool(context)

    suspend fun run(args: JsonObject): JsonObject {
        val request = parseComposeArgs(args)
        val resolved = resolve(request) ?: return choices(request)
        val settings = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.phoneTools3
        val direct = when (request.kind) {
            Kind.Call -> settings?.callDirect == true && request.direct != false && granted(Manifest.permission.CALL_PHONE)
            Kind.Sms -> settings?.smsDirect == true && request.direct != false && granted(Manifest.permission.SEND_SMS)
            Kind.Email -> false
        }
        val who = if (resolved.name != null) "${resolved.name} (${resolved.address})" else resolved.address
        val question = when (request.kind) {
            Kind.Call -> confirmations.text(if (direct) R.string.pt3_compose_call_direct else R.string.pt3_compose_call, who)
            Kind.Sms -> confirmations.text(if (direct) R.string.pt3_compose_sms_direct else R.string.pt3_compose_sms, who, request.body.orEmpty())
            Kind.Email -> confirmations.text(R.string.pt3_compose_email, who, request.subject.orEmpty(), request.body.orEmpty())
        }
        val title = confirmations.text(
            when (request.kind) {
                Kind.Call -> R.string.pt3_compose_call_title
                Kind.Sms -> R.string.pt3_compose_sms_title
                Kind.Email -> R.string.pt3_compose_email_title
            },
        )
        if (request.kind == Kind.Sms && direct) {
            // Asked first; sent from here, with the reports waited for.
            confirmations.confirm(PhoneTool.Compose, question, title, always = true) { }
            return sendSms(resolved.address, request.body.orEmpty(), resolved.name)
        }
        val intent = intent(request, resolved.address, direct)
        if (intent.resolveActivity(context.packageManager) == null) throw PhoneToolException("The phone has no app for that.")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        confirmations.confirm(PhoneTool.Compose, question, title, needsActivity = true, always = true) { from -> from.startActivity(intent) }
        return buildJsonObject {
            put("kind", request.kind.wire)
            put("to", resolved.address)
            resolved.name?.let { put("name", it) }
            put("how", if (direct) "placed" else "prefilled")
            put(
                "note",
                if (direct) "The call was placed." else "The ${appName(request.kind)} app is open, filled in; the user presses ${if (request.kind == Kind.Call) "Call" else "Send"} there.",
            )
        }
    }

    private class Resolved(val address: String, val name: String?)

    /** The number or address to use; null when a name matched several or none (the agent is told which). */
    private fun resolve(request: PhoneComposeRequest): Resolved? = when (request.recipient) {
        PhoneComposeRequest.Recipient.Number, PhoneComposeRequest.Recipient.Address -> Resolved(request.to, null)
        PhoneComposeRequest.Recipient.Name -> {
            if (!contacts.allowed()) throw PhoneToolException("Luna can't look up names in the contacts: give a number or an address.")
            val found = matches(request)
            found.singleOrNull()?.let { (name, address) -> Resolved(address, name) }
        }
    }

    /** (name, number or address) for each way to reach someone matching the name. */
    private fun matches(request: PhoneComposeRequest): List<Pair<String, String>> {
        val field = if (request.kind == Kind.Email) "emails" else "phones"
        return contacts.search(request.to, CHOICES, setOf("phone", "email")).flatMap { person ->
            val name = (person["name"] as? JsonPrimitive)?.content ?: return@flatMap emptyList()
            (person[field] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.map { name to it }
        }.distinct()
    }

    private fun choices(request: PhoneComposeRequest): JsonObject {
        val found = matches(request).take(CHOICES)
        // The numbers themselves only while the agent may read the contacts anyway (the Contacts tool is on).
        val shareable = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value
            ?.let { PhoneTool.Contacts in it.enabledPhoneTools() } == true
        return buildJsonObject {
            put("done", false)
            put("choices", JsonArray(found.map { (name, address) -> buildJsonObject { put("name", name); if (shareable) put("to", address) } }))
            put(
                "note",
                if (found.isEmpty()) "No contact matches that name with a ${if (request.kind == Kind.Email) "email address" else "phone number"}; ask the user."
                else "Several matches: ask the user which, then call this again with that number or address in to.",
            )
        }
    }

    private fun intent(request: PhoneComposeRequest, to: String, direct: Boolean): Intent = when (request.kind) {
        Kind.Call -> Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", to, null))
        Kind.Sms -> Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", to, null)).putExtra("sms_body", request.body.orEmpty())
        Kind.Email -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            request.subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
            request.body?.let { putExtra(Intent.EXTRA_TEXT, it) }
        }
    }

    /** Sends [body] to [to] in as many parts as it takes, and waits a little for the radio to report each one. */
    private suspend fun sendSms(to: String, body: String, name: String?): JsonObject {
        val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(SmsManager::class.java) else {
            @Suppress("DEPRECATION") SmsManager.getDefault()
        } ?: throw PhoneToolException("The phone can't send texts.")
        val parts = sms.divideMessage(body)
        // An action of its own for this text, so two sent at once don't read each other's reports.
        val action = "${context.packageName}.pt3.SMS_SENT." + UUID.randomUUID()
        val reports = Channel<Boolean>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                reports.trySend(resultCode == Activity.RESULT_OK)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        val got = mutableListOf<Boolean>()
        try {
            val sent = ArrayList(parts.indices.map { i ->
                PendingIntent.getBroadcast(context, (action + i).hashCode(), Intent(action).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
            })
            // One daily limit with the texts Hermes sends back to the trusted number (messages4/Messages4Relay.kt).
            dev.hermeskotlin.android.messages4.Messages4SmsLimit.claim(action)
            try {
                sms.sendMultipartTextMessage(to, null, parts, sent, null)
            } catch (e: Exception) {
                dev.hermeskotlin.android.messages4.Messages4SmsLimit.release(action)
                throw PhoneToolException("The phone couldn't send the text (${e::class.simpleName}).")
            }
            withTimeoutOrNull(REPORT_WAIT_MS) {
                while (got.size < parts.size) {
                    val ok = reports.receive()
                    got += ok
                    if (!ok) break
                }
            }
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
        val outcome = smsOutcome(parts.size, got)
        if (outcome == PhoneSmsOutcome.Failed) throw PhoneToolException("The text to $to failed to send; the phone's radio refused it.")
        return buildJsonObject {
            put("kind", "sms")
            put("to", to)
            name?.let { put("name", it) }
            put("how", "sent")
            put("status", outcome.wire)
            put("parts", parts.size)
            if (outcome == PhoneSmsOutcome.Unconfirmed) put("note", "The phone hadn't confirmed every part yet; it may still go.")
        }
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun appName(kind: Kind) = when (kind) {
        Kind.Call -> "phone"
        Kind.Sms -> "messages"
        Kind.Email -> "mail"
    }

    private companion object {
        const val CHOICES = 5
        const val REPORT_WAIT_MS = 20_000L
    }
}
