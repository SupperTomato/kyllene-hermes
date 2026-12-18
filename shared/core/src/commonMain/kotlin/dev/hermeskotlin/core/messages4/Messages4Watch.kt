package dev.hermeskotlin.core.messages4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A standing rule the phone checks by itself (R3-32-4, after Phone-Senses' `plugin/watch.py`, MIT): a notification
 * from an app and/or with some words, a text from a sender and/or with some words, or the battery dropping below a
 * level (once, then again only after it rose [REARM_MARGIN] points above it). A match raises a notification on the
 * phone; it tells the agent too only when the rule asks for it and Settings allows it.
 */
@Serializable
data class WatchRule(
    val id: String,
    val kind: Kind,
    /** For notifications: part of the app's name or package. */
    val app: String? = null,
    /** For texts: part of the sender's number or name. */
    val from: String? = null,
    /** Words the notification or text must hold. */
    val contains: String? = null,
    /** For the battery: the level it must drop below. */
    val percent: Int? = null,
    val label: String? = null,
    /** Send the match to the chat the rule was added from, when Settings allows it. */
    val tellAgent: Boolean = false,
    /** Where it was added: the chat a match is told to. */
    val gateway: String? = null,
    val profile: String? = null,
    val chatId: String? = null,
    val chatTitle: String? = null,
    val createdAt: Long = 0,
    /** The battery rule fired and waits for the level to rise again. */
    val fired: Boolean = false,
    val lastFiredAt: Long = 0,
    val fireCount: Int = 0,
) {
    @Serializable
    enum class Kind(val wire: String) { Notification("notification"), Sms("sms"), BatteryBelow("battery_below") }

    /** What the rule watches for, in words: its label, or what it matches. */
    fun describe(): String = label?.takeIf { it.isNotBlank() } ?: when (kind) {
        Kind.BatteryBelow -> "battery below $percent%"
        Kind.Notification -> "notification" + listOfNotNull(app?.let { "from '$it'" }, contains?.let { "with '$it'" }).joinToString(" ", prefix = " ")
        Kind.Sms -> "text" + listOfNotNull(from?.let { "from '$it'" }, contains?.let { "with '$it'" }).joinToString(" ", prefix = " ")
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("kind", kind.wire)
        put("watches", describe())
        app?.let { put("app", it) }
        from?.let { put("from", it) }
        contains?.let { put("contains", it) }
        percent?.let { put("percent", it) }
        put("tell_agent", tellAgent)
        if (fireCount > 0) put("fired_times", fireCount)
    }

    companion object {
        /** The battery rule fires again only once the level rose above [percent] + this. */
        const val REARM_MARGIN = 5
        const val MAX_RULES = 20
        const val MAX_FIELD = 80
    }
}

/** What the agent asked of `phone_watch`. */
sealed interface WatchRequest {
    data class Add(val kind: WatchRule.Kind, val app: String?, val from: String?, val contains: String?, val percent: Int?, val label: String?, val tellAgent: Boolean) : WatchRequest
    data object ListAll : WatchRequest
    data class Remove(val id: String) : WatchRequest
    data object Check : WatchRequest
}

fun parseWatchArgs(args: JsonObject): WatchRequest {
    fun str(name: String): String? = (args[name] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }?.also {
        if (it.length > WatchRule.MAX_FIELD) throw PhoneToolException("$name is at most ${WatchRule.MAX_FIELD} characters.")
        if (messages4Hidden(it)) throw PhoneToolException("$name has hidden characters in it.")
    }
    return when (val action = str("action")?.lowercase() ?: "list") {
        "list" -> WatchRequest.ListAll
        "check" -> WatchRequest.Check
        "remove" -> WatchRequest.Remove(str("id") ?: throw PhoneToolException("remove needs the rule's id (from list)."))
        "add" -> {
            val kind = str("kind")?.lowercase()?.let { w -> WatchRule.Kind.entries.firstOrNull { it.wire == w } }
                ?: throw PhoneToolException("kind is notification, sms or battery_below.")
            val app = str("app")
            val from = str("from")
            val contains = str("contains")
            val percent = (args["percent"] as? JsonPrimitive)?.content?.toIntOrNull()
            when (kind) {
                WatchRule.Kind.Notification -> if (app == null && contains == null) throw PhoneToolException("A notification rule needs app and/or contains.")
                WatchRule.Kind.Sms -> if (from == null && contains == null) throw PhoneToolException("An sms rule needs from and/or contains.")
                WatchRule.Kind.BatteryBelow -> if (percent == null || percent !in 1..99) throw PhoneToolException("A battery_below rule needs percent, 1 to 99.")
            }
            val tell = (args["tell_agent"] as? JsonPrimitive)?.content == "true"
            WatchRequest.Add(
                kind,
                app.takeIf { kind == WatchRule.Kind.Notification },
                from.takeIf { kind == WatchRule.Kind.Sms },
                contains.takeIf { kind != WatchRule.Kind.BatteryBelow },
                percent.takeIf { kind == WatchRule.Kind.BatteryBelow },
                str("label")?.take(60),
                tell,
            )
        }
        else -> throw PhoneToolException("action is add, list, check or remove.")
    }
}

/** The matching, apart from Android so it can be tested. */
object WatchMatch {
    private fun has(hay: String?, needle: String?): Boolean = needle.isNullOrBlank() || (hay ?: "").contains(needle.trim(), ignoreCase = true)

    fun notification(rule: WatchRule, notice: Messages4Notice): Boolean {
        if (rule.kind != WatchRule.Kind.Notification) return false
        val app = rule.app
        if (!app.isNullOrBlank() && !(has(notice.appLabel, app) || has(notice.app, app))) return false
        return has("${notice.title} ${notice.text} ${notice.conversation.orEmpty()}", rule.contains)
    }

    /** A text from [number] (shown as [name] when it's a contact) saying [body]. */
    fun sms(rule: WatchRule, number: String, name: String?, body: String): Boolean {
        if (rule.kind != WatchRule.Kind.Sms) return false
        val want = rule.from
        if (!want.isNullOrBlank()) {
            val wantDigits = want.filter { it.isDigit() }
            val numDigits = number.filter { it.isDigit() }
            val byNumber = wantDigits.length >= 6 && numDigits.isNotEmpty() && (numDigits.endsWith(wantDigits.takeLast(10)) || wantDigits.endsWith(numDigits.takeLast(10)))
            if (!byNumber && !has(number, want) && !has(name, want)) return false
        }
        return has(body, rule.contains)
    }

    /** One battery check: (alert now, the rule's fired state to keep). Never while charging. */
    fun battery(rule: WatchRule, percent: Int?, charging: Boolean): Pair<Boolean, Boolean> {
        val limit = rule.percent ?: return false to rule.fired
        if (percent == null) return false to rule.fired
        if (rule.fired) return false to (percent <= limit + WatchRule.REARM_MARGIN)
        if (percent < limit && !charging) return true to true
        return false to false
    }
}

/** The rules, kept in the app's encrypted store on this phone. */
class WatchRules(private val store: KeyValueStore, private val now: () -> Long) {
    private val lock = Mutex()
    private var loaded = false
    private val _rules = MutableStateFlow<List<WatchRule>>(emptyList())
    val rules: StateFlow<List<WatchRule>> = _rules.asStateFlow()

    suspend fun load(): List<WatchRule> = lock.withLock { loadLocked() }

    private suspend fun loadLocked(): List<WatchRule> {
        if (!loaded) {
            loaded = true
            _rules.value = runCatching { store.get(KEY)?.let { HermesJson.decodeFromString(ListSerializer(WatchRule.serializer()), it) } }.getOrNull().orEmpty()
        }
        return _rules.value
    }

    private suspend fun save(next: List<WatchRule>) {
        _rules.value = next
        runCatching { store.put(KEY, HermesJson.encodeToString(ListSerializer(WatchRule.serializer()), next)) }
    }

    suspend fun add(rule: WatchRule): WatchRule = lock.withLock {
        val all = loadLocked()
        if (all.size >= WatchRule.MAX_RULES) throw PhoneToolException("There are ${WatchRule.MAX_RULES} rules already; remove one first.")
        val made = rule.copy(createdAt = if (rule.createdAt > 0) rule.createdAt else now())
        save(all + made)
        made
    }

    suspend fun remove(id: String): Boolean = lock.withLock {
        val all = loadLocked()
        if (all.none { it.id == id }) return@withLock false
        save(all.filter { it.id != id })
        true
    }

    suspend fun removeAll() = lock.withLock {
        loadLocked()
        save(emptyList())
    }

    /** Records that [id] fired (and, for the battery, its armed state). */
    suspend fun fired(id: String, fired: Boolean, counts: Boolean) = lock.withLock {
        val all = loadLocked()
        save(all.map { if (it.id == id) it.copy(fired = fired, lastFiredAt = if (counts) now() else it.lastFiredAt, fireCount = it.fireCount + if (counts) 1 else 0) else it })
    }

    fun listJson(): JsonArray = JsonArray(_rules.value.map { it.toJson() })

    private companion object {
        const val KEY = "messages4.watch_rules"
    }
}

/** Invisible or direction-changing characters someone could hide words with. */
internal fun messages4Hidden(text: String, newlines: Boolean = false): Boolean = text.any { c ->
    (c.isISOControl() && !(newlines && (c == '\n' || c == '\t'))) ||
        c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' || c == '\uFEFF'
}
