package dev.hermeskotlin.android.phone

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.tools3.PhoneIntentExtra
import dev.hermeskotlin.core.phone.tools3.PhoneIntentRequest
import dev.hermeskotlin.core.phone.tools3.PhoneIntentRules
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.context.GlobalContext

/**
 * `phone_intent`: starts an activity or sends a broadcast with an action, data, a target app and extras, for Tasker,
 * MacroDroid and app deep links. Only to actions or apps on the user's allowlist (Settings › Phone tools › Intents), never
 * the dangerous ones even then ([PhoneIntentRules]), and every one is asked first, showing all of it. Nothing is granted
 * with it: no URI permissions, no flags but a new task. Behaviour after hermes-android's android_send_intent and
 * android_broadcast (AppIntentExecutor, MIT).
 */
internal class Tools3Intent(private val context: Context, private val confirmations: PhoneConfirmations) {

    suspend fun run(args: JsonObject): JsonObject {
        val request = PhoneIntentRules.parse(args)
        val allowlist = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value?.phoneTools3?.intentAllow.orEmpty()
        PhoneIntentRules.refusal(request, allowlist)?.let { throw PhoneToolException(it) }
        val intent = build(request)
        if (!request.broadcast) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val question = PhoneIntentRules.describe(request, labels())
        confirmations.confirm(
            PhoneTool.Intent, question, confirmations.text(R.string.pt3_intent_title),
            needsActivity = !request.broadcast, always = true,
        ) { from ->
            try {
                if (request.broadcast) from.sendBroadcast(intent) else from.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                throw PhoneToolException("No app on the phone takes that intent.")
            }
        }
        return buildJsonObject {
            put("sent", if (request.broadcast) "broadcast" else "activity")
            put("action", request.action)
            request.pkg?.let { put("package", it) }
            put("note", if (request.broadcast) "Android doesn't say whether an app received a broadcast." else "The app opened, if it takes it.")
        }
    }

    private fun build(request: PhoneIntentRequest): Intent {
        val intent = Intent(request.action)
        val uri = request.data?.let(Uri::parse)
        when {
            uri != null && request.mimeType != null -> intent.setDataAndType(uri, request.mimeType)
            uri != null -> intent.data = uri
            request.mimeType != null -> intent.type = request.mimeType
        }
        request.pkg?.let { intent.setPackage(it) }
        request.component?.let { intent.component = ComponentName(request.pkg!!, it) }
        for ((key, value) in request.extras) {
            when (value) {
                is PhoneIntentExtra.Text -> intent.putExtra(key, value.value)
                is PhoneIntentExtra.Whole -> if (value.value in Int.MIN_VALUE..Int.MAX_VALUE) intent.putExtra(key, value.value.toInt()) else intent.putExtra(key, value.value)
                is PhoneIntentExtra.Number -> intent.putExtra(key, value.value)
                is PhoneIntentExtra.Flag -> intent.putExtra(key, value.value)
            }
        }
        return intent
    }

    private fun labels() = PhoneIntentRules.Labels(
        activity = confirmations.text(R.string.pt3_intent_activity),
        broadcast = confirmations.text(R.string.pt3_intent_broadcast),
        action = confirmations.text(R.string.pt3_intent_action),
        app = confirmations.text(R.string.pt3_intent_app),
        anyApp = confirmations.text(R.string.pt3_intent_any_app),
        component = confirmations.text(R.string.pt3_intent_component),
        data = confirmations.text(R.string.pt3_intent_data),
        type = confirmations.text(R.string.pt3_intent_type),
        extra = confirmations.text(R.string.pt3_intent_extra),
    )
}
