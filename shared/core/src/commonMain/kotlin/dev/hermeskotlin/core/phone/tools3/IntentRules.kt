package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.hidden
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** One extra of an intent: text, a whole number, a number or true/false. */
sealed interface PhoneIntentExtra {
    data class Text(val value: String) : PhoneIntentExtra
    data class Whole(val value: Long) : PhoneIntentExtra
    data class Number(val value: Double) : PhoneIntentExtra
    data class Flag(val value: Boolean) : PhoneIntentExtra

    /** As the question shows it. */
    fun shown(): String = when (this) {
        is Text -> "“$value”"
        is Whole -> value.toString()
        is Number -> value.toString()
        is Flag -> value.toString()
    }
}

/**
 * `phone_intent`: an Android intent to start an activity ([broadcast] false) or a broadcast, with its [action], and
 * optionally a [data] URI, a target [pkg] (and [component] class in it), a [mimeType] and [extras].
 */
data class PhoneIntentRequest(
    val broadcast: Boolean,
    val action: String,
    val data: String? = null,
    val pkg: String? = null,
    val component: String? = null,
    val mimeType: String? = null,
    val extras: Map<String, PhoneIntentExtra> = emptyMap(),
)

/**
 * What the Intents tool may send: only actions or packages on the user's allowlist, and never the dangerous ones even
 * then. The denylists follow hermes-android's AppIntentExecutor (MIT): package install and removal, factory reset and
 * shutdown, placing calls, every settings and provider action, the URI schemes that get around them (intent:, market:,
 * tel:, sms: and the like, file: and content:), and system namespaces for broadcasts; added here: device-admin and
 * policy actions, and Luna itself (an intent must never answer Luna's own questions).
 */
object PhoneIntentRules {
    val BLOCKED_ACTIONS = setOf(
        "android.intent.action.INSTALL_PACKAGE", "android.intent.action.DELETE", "android.intent.action.UNINSTALL_PACKAGE",
        "android.intent.action.PACKAGE_INSTALL", "android.intent.action.MASTER_CLEAR", "android.intent.action.FACTORY_RESET",
        "android.intent.action.ACTION_SHUTDOWN", "android.intent.action.REQUEST_SHUTDOWN", "android.intent.action.REBOOT",
        "android.intent.action.CALL", "android.intent.action.CALL_PRIVILEGED", "android.intent.action.CALL_EMERGENCY",
        "android.intent.action.SENDTO", "android.intent.action.CHOOSER",
    )
    val BLOCKED_ACTION_PREFIXES = listOf("android.settings.", "android.provider.action.", "android.app.action.", "android.nfc.", "android.bluetooth.adapter.action.REQUEST_")
    val BLOCKED_SCHEMES = setOf("intent", "market", "tel", "sms", "smsto", "mms", "mmsto", "content", "file", "javascript", "data", "package", "android-app")
    val BROADCAST_BLOCKED_PREFIXES = listOf("android.", "com.android.", "java.", "javax.", "kotlin.", "com.google.", "google.")

    /** Luna's own packages (the release, dev and upstream builds): nothing is ever sent to them. */
    val OWN_PREFIXES = listOf("io.github.suppertomato.luna", "dev.herald.", "dev.hermeskotlin.")

    private val NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*$")
    private val ACTION = Regex("^[A-Za-z0-9_.:-]{1,200}$")
    private val KEY = Regex("^[A-Za-z0-9_.:-]{1,100}$")
    private val MIME = Regex("^[a-z0-9.+-]+/[a-z0-9.+*-]+$")
    const val MAX_EXTRAS = 20
    const val MAX_EXTRA_TEXT = 2_000
    const val MAX_DATA = 2_000

    fun parse(args: JsonObject): PhoneIntentRequest {
        val broadcast = when (val kind = args.tools3String("kind")?.trim()?.lowercase() ?: "activity") {
            "activity" -> false
            "broadcast" -> true
            else -> throw PhoneToolException("kind is activity or broadcast, not $kind.")
        }
        val action = args.tools3String("action")?.trim()?.takeIf { it.isNotEmpty() } ?: throw PhoneToolException("action is the intent's action.")
        if (!ACTION.matches(action)) throw PhoneToolException("action has characters an intent action can't have.")
        val pkg = args.tools3String("package")?.trim()?.takeIf { it.isNotEmpty() }
        if (pkg != null && (pkg.length > 200 || !NAME.matches(pkg))) throw PhoneToolException("package isn't a package name.")
        val component = args.tools3String("component")?.trim()?.takeIf { it.isNotEmpty() }
        if (component != null) {
            if (pkg == null) throw PhoneToolException("component needs package.")
            if (component.length > 300 || !NAME.matches(component.removePrefix("."))) throw PhoneToolException("component isn't a class name.")
        }
        val data = args.tools3String("data")?.trim()?.takeIf { it.isNotEmpty() }
        if (data != null && (data.length > MAX_DATA || hidden(data, newlines = false) || ' ' in data)) {
            throw PhoneToolException("data is a URI of at most $MAX_DATA characters, with no spaces or hidden characters.")
        }
        val mime = args.tools3String("mime_type")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (mime != null && !MIME.matches(mime)) throw PhoneToolException("mime_type is like text/plain.")
        val raw = args["extras"]?.takeIf { it != JsonNull }
        val extras = when (raw) {
            null -> emptyMap()
            is JsonObject -> raw.entries.associate { (key, value) -> key to extra(key, value) }
            else -> throw PhoneToolException("extras is an object of names to text, numbers or true/false.")
        }
        if (extras.size > MAX_EXTRAS) throw PhoneToolException("At most $MAX_EXTRAS extras.")
        return PhoneIntentRequest(broadcast, action, data, pkg, component?.let { if (it.startsWith(".")) pkg + it else it }, mime, extras)
    }

    private fun extra(key: String, value: kotlinx.serialization.json.JsonElement): PhoneIntentExtra {
        if (!KEY.matches(key)) throw PhoneToolException("The extra name $key has characters a name can't have.")
        val p = value as? JsonPrimitive ?: throw PhoneToolException("Extra $key is text, a number or true/false.")
        if (p.isString) {
            if (p.content.length > MAX_EXTRA_TEXT) throw PhoneToolException("Extra $key is at most $MAX_EXTRA_TEXT characters.")
            if (hidden(p.content, newlines = true)) throw PhoneToolException("Extra $key has hidden characters in it.")
            return PhoneIntentExtra.Text(p.content)
        }
        p.booleanOrNull?.let { return PhoneIntentExtra.Flag(it) }
        p.longOrNull?.let { return PhoneIntentExtra.Whole(it) }
        p.content.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { return PhoneIntentExtra.Number(it) }
        throw PhoneToolException("Extra $key is text, a number or true/false.")
    }

    /** Why [request] may not be sent, or null when it may: blocked whatever the allowlist says, then the allowlist. */
    fun refusal(request: PhoneIntentRequest, allowlist: List<String>): String? {
        val action = request.action
        if (action in BLOCKED_ACTIONS || BLOCKED_ACTION_PREFIXES.any { action.startsWith(it) }) {
            return "The action $action is never sent from Luna, for safety."
        }
        if (request.broadcast && (!action.contains('.') || BROADCAST_BLOCKED_PREFIXES.any { action.startsWith(it) })) {
            return "System broadcasts ($action) are never sent from Luna; only an app's own actions are."
        }
        request.data?.let { data ->
            val scheme = data.lowercase().substringBefore("://").substringBefore(':').trim()
            if (!data.contains(':')) return "data must be a URI with a scheme, like https://…"
            if (scheme in BLOCKED_SCHEMES) return "URIs starting $scheme: are never sent from Luna, for safety."
        }
        val target = request.pkg ?: request.component?.substringBeforeLast('.')
        if (target != null && OWN_PREFIXES.any { target.startsWith(it) }) return "Luna doesn't send intents to itself."
        val allowed = allowlist.map { it.trim() }.filter { it.isNotEmpty() }
        if (action !in allowed && (request.pkg == null || request.pkg !in allowed)) {
            return "The user hasn't allowed the action $action" + (request.pkg?.let { " or the app $it" } ?: "") +
                " in Settings › Phone tools › Intents; ask them to add it there first."
        }
        return null
    }

    /** An allowlist entry the user typed, as kept; null for one that can't be an action or package name. */
    fun entry(typed: String): String? {
        val text = typed.trim()
        return text.takeIf { it.length in 3..200 && ACTION.matches(it) && it.contains('.') && OWN_PREFIXES.none { p -> it.startsWith(p) } }
    }

    /** The words of the question, in the user's language. */
    data class Labels(
        val activity: String = "Open in an app",
        val broadcast: String = "Send a broadcast",
        val action: String = "Action",
        val app: String = "App",
        val anyApp: String = "any app that takes it",
        val component: String = "Component",
        val data: String = "Data",
        val type: String = "Type",
        val extra: String = "Extra",
    )

    /** What will happen, every part of it, for the question. */
    fun describe(request: PhoneIntentRequest, labels: Labels = Labels()): String = buildString {
        append(if (request.broadcast) labels.broadcast else labels.activity)
        append('\n').append(labels.action).append(": ").append(request.action)
        append('\n').append(labels.app).append(": ").append(request.pkg ?: labels.anyApp)
        request.component?.let { append('\n').append(labels.component).append(": ").append(it) }
        request.data?.let { append('\n').append(labels.data).append(": ").append(it) }
        request.mimeType?.let { append('\n').append(labels.type).append(": ").append(it) }
        for ((key, value) in request.extras) append('\n').append(labels.extra).append(' ').append(key).append(" = ").append(value.shown())
    }
}
