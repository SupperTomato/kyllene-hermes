package dev.hermeskotlin.core.voice

/**
 * Notifications that are never read aloud nor handed on (R3-13-14, after jarvis-hermes' PrivacyFilter, reimplemented):
 * one-time codes, sign-in and two-factor prompts and banking alerts, told by their words (in English, German, French,
 * Spanish, Hungarian, Portuguese and Chinese, the app's languages) or by the app they come from (authenticators and
 * the like), plus the apps and words the user adds. A code on its own ("123456 is your code") counts too.
 */
object NoticePrivacy {
    /** Authenticator and password-manager apps: everything they post is private. */
    val PRIVATE_APPS: Set<String> = setOf(
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator",
        "com.duo.android",
        "com.authy.authy",
        "com.lastpass.authenticator",
        "org.fedorahosted.freeotp",
        "org.liberty.android.freeotpplus",
        "com.beemdevelopment.aegis",
        "com.yubico.yubioath",
        "proton.android.authenticator",
        "com.x8bit.bitwarden",
        "com.onepassword.android",
        "com.agilebits.onepassword",
        "com.samsung.android.samsungpass",
        "com.google.android.gms.auth",
    )

    private val PATTERNS: List<Regex> = listOf(
        // Codes and sign-ins.
        "\\botp\\b", "\\b2fa\\b", "\\bmfa\\b", "\\bpasscode\\b", "\\bpin\\b", "verification code", "verify your", "security code",
        "one[- ]?time (code|password|pin|passcode)", "log[- ]?in code", "sign[- ]?in (code|attempt|request)", "authenticat",
        "confirmation code", "access code", "\\bcode is\\b", "is your code", "your code", "do not share", "don['’]t share",
        "password reset", "reset your password",
        // Banking and payments.
        "\\bbank\\b", "banking", "credit card", "debit card", "card ending", "transaction", "account balance", "overdraft",
        "\\bpayment\\b", "\\bpaid\\b", "withdrawal", "deposit", "transfer of", "\\biban\\b",
        // German, French, Spanish, Portuguese, Hungarian.
        "bestätigungscode", "sicherheitscode", "einmalpasswort", "überweisung", "kontostand",
        "code de vérification", "code de sécurité", "virement", "solde",
        "código de verificación", "código de seguridad", "transferencia", "código de verificação", "transferência", "saldo",
        "ellenőrző kód", "biztonsági kód", "egyszer használatos", "átutalás", "egyenleg",
        // Chinese.
        "验证码", "校验码", "动态码", "动态密码", "安全码", "登录码", "银行", "余额", "转账", "支付", "付款", "交易", "信用卡", "储蓄卡",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** A code by itself: 4 to 8 digits standing alone (`123456`, `123-456`), as a code message is. */
    private val BARE_CODE = Regex("(?<![\\d.,:/])\\d{3}[- ]?\\d{3}(?![\\d.,:/])|(?<![\\d.,:/])\\d{4,8}(?![\\d.,:/%])")
    private val CODE_WORD = Regex("\\bcode\\b|码|kód|código|\\bcodice\\b", RegexOption.IGNORE_CASE)

    /**
     * Whether a notification from [app] titled [title] saying [text] is private. [extraApps] and [extraWords] are the
     * user's own (Settings › Voice › Read notifications aloud).
     */
    fun isPrivate(app: String, title: String, text: String, extraApps: Collection<String> = emptyList(), extraWords: Collection<String> = emptyList()): Boolean {
        if (app in PRIVATE_APPS || app in extraApps) return true
        val haystack = "$title\n$text"
        if (PATTERNS.any { it.containsMatchIn(haystack) }) return true
        if (extraWords.any { it.isNotBlank() && haystack.contains(it.trim(), ignoreCase = true) }) return true
        // A number on its own with the word "code" is a code whatever else it says.
        return CODE_WORD.containsMatchIn(haystack) && BARE_CODE.containsMatchIn(haystack)
    }

    /** What's said for a notification read as who it's from only: "WhatsApp. Jane", or the app alone. */
    fun senderOnly(appLabel: String, title: String): String {
        val app = appLabel.trim()
        val who = title.trim()
        return when {
            who.isEmpty() || who.equals(app, ignoreCase = true) -> app
            app.isEmpty() -> who
            else -> "$app. $who"
        }
    }
}
