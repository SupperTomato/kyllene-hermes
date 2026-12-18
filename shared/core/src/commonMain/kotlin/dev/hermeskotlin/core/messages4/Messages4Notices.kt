package dev.hermeskotlin.core.messages4

import dev.hermeskotlin.core.voice.NoticePrivacy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

/** Another app's notification as the agent-facing features see it, read from Android's listener. */
data class Messages4Notice(
    /** Android's key for it: the same notification updated keeps its key. */
    val key: String,
    val app: String,
    val appLabel: String,
    val title: String,
    val text: String,
    /** A conversation's title (a group's name), when the app posts it as one. */
    val conversation: String? = null,
    /** Who wrote the newest message, when the app says. */
    val sender: String? = null,
    val group: Boolean = false,
    val category: String? = null,
    /** VISIBILITY_SECRET: the app hides it from the lock screen altogether. */
    val secret: Boolean = false,
    val ongoing: Boolean = false,
    val groupSummary: Boolean = false,
    /** Posted by Luna itself. */
    val own: Boolean = false,
    val at: Long = 0,
)

/**
 * The privacy filter in front of everything the agent can learn of other apps' notifications (R3-18-6, reimplemented
 * after hermes-mobile's NotificationPrivacyGuard, which has no licence): fail-closed, it drops Luna's own, system
 * noise (progress, calls, navigation, alarms, transport, status), secret lock-screen notices, password managers,
 * authenticators, banking, payment and crypto apps, anything with a one-time code or banking words ([NoticePrivacy],
 * shared with reading aloud), the user's own blocked words, and every app the user didn't pick.
 */
object Messages4NoticeFilter {
    /** Why a notification was kept from the agent. */
    enum class Drop { Own, Summary, Ongoing, System, Category, Secret, SensitiveApp, Private, Word, NotChosen, Empty }

    /** Android's own and system packages: never handed on. */
    val SYSTEM_APPS: Set<String> = setOf(
        "android", "com.android.systemui", "com.android.phone", "com.android.server.telecom", "com.android.settings",
        "com.android.providers.downloads", "com.android.vending", "com.google.android.gms", "com.google.android.gsf",
        "com.android.shell", "com.android.bluetooth", "com.android.nfc", "com.samsung.android.lool", "com.sec.android.app.launcher",
        "com.samsung.android.app.smartcapture", "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
        "com.samsung.android.incallui", "com.android.incallui",
    )

    /** Notification categories that are system noise, calls or navigation: never handed on. */
    val BLOCKED_CATEGORIES: Set<String> = setOf("sys", "service", "progress", "transport", "alarm", "call", "navigation", "status", "stopwatch", "location_sharing", "missed_call")

    /** Words in a package name that mark a password manager, authenticator, bank, payment or crypto app. */
    private val SENSITIVE_TOKENS = listOf(
        "1password", "onepassword", "bitwarden", "lastpass", "dashlane", "keepass", "enpass", "nordpass", "proton.pass", "keeper",
        "authenticator", "authy", "aegis", "freeotp", "yubico", "otp", "2fa", "duo.android", "samsungpass",
        "bank", "banking", "wallet", "paypal", "venmo", "squareup.cash", "revolut", "transferwise", "wise.android", "monzo", "n26",
        "starling", "chase", "wellsfargo", "barclays", "hsbc", "santander", "otpbank", "raiffeisen", "erste", "unicredit",
        "crypto", "coinbase", "binance", "kraken", "metamask", "trustwallet", "ledger", "exodus", "blockchain", "bitpanda",
        "alipay", "unionpay", "walletnfcrel", "paytm", "phonepe", "finance", "invest", "trading", "broker",
    )

    /** Whether [app] is a password manager, authenticator, bank, payment or crypto app, or listed as private. */
    fun sensitiveApp(app: String): Boolean {
        val id = app.lowercase()
        if (id in NoticePrivacy.PRIVATE_APPS) return true
        val parts = id.split('.', '_', '-')
        return SENSITIVE_TOKENS.any { token ->
            when {
                token.contains('.') -> token in id
                // A short word only at a part's start or end: "otpbank", "mybank", never "hotpot".
                token.length <= 4 -> parts.any { it.startsWith(token) || it.endsWith(token) }
                else -> parts.any { it.contains(token) }
            }
        }
    }

    /**
     * Why [notice] is kept from the agent, or null when it may go. [chosen] are the apps the user picked for this use
     * (null: no pick needed, as for watch rules, which never send the notification itself). [blockWords] are the
     * user's own.
     */
    fun drop(notice: Messages4Notice, chosen: Collection<String>?, blockWords: Collection<String> = emptyList()): Drop? = when {
        notice.own -> Drop.Own
        notice.groupSummary -> Drop.Summary
        notice.ongoing -> Drop.Ongoing
        notice.app in SYSTEM_APPS -> Drop.System
        notice.category != null && notice.category in BLOCKED_CATEGORIES -> Drop.Category
        notice.secret -> Drop.Secret
        sensitiveApp(notice.app) -> Drop.SensitiveApp
        chosen != null && notice.app !in chosen -> Drop.NotChosen
        notice.title.isBlank() && notice.text.isBlank() -> Drop.Empty
        NoticePrivacy.isPrivate(notice.app, notice.title, notice.text) || Messages4Otp.hasCode(notice.title) || Messages4Otp.hasCode(notice.text) -> Drop.Private
        blockWords.any { it.isNotBlank() && ("${notice.title}\n${notice.text}").contains(it.trim(), ignoreCase = true) } -> Drop.Word
        else -> null
    }

    const val MAX_TITLE = 200
    const val MAX_TEXT = 2000
}

/**
 * [this] as the agent reads it, as much as [mode] lets through. Codes are masked before anything else, and the text is
 * replaced by its facts ([Messages4Facts]) while [textPrivate] is on.
 */
fun Messages4Notice.forAgent(mode: ForwardMode, textPrivate: Boolean): JsonObject = buildJsonObject {
    put("app", appLabel.ifBlank { app })
    put("package", app)
    if (at > 0) put("at", Instant.fromEpochMilliseconds(at).toString())
    category?.let { put("category", it) }
    // Who it's from: the sender of a message, else the title of a conversation, which names the person.
    val from = sender ?: if (conversation != null || category == "msg") title else null
    from?.takeIf { it.isNotBlank() }?.let { put("from", Messages4Otp.mask(it.take(Messages4NoticeFilter.MAX_TITLE))) }
    if (group) put("group", conversation?.let { Messages4Otp.mask(it.take(Messages4NoticeFilter.MAX_TITLE)) } ?: "")
    if (mode == ForwardMode.Title || mode == ForwardMode.Full) put("title", Messages4Otp.mask(title.take(Messages4NoticeFilter.MAX_TITLE)))
    if (mode == ForwardMode.Full && text.isNotBlank()) {
        val clipped = text.take(Messages4NoticeFilter.MAX_TEXT)
        if (textPrivate) put("facts", Messages4Facts.of(clipped, from)) else put("text", Messages4Otp.mask(clipped))
    }
}
