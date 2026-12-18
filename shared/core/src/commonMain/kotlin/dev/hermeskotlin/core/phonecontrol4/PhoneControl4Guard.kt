package dev.hermeskotlin.core.phonecontrol4

import dev.hermeskotlin.core.messages4.Messages4NoticeFilter

/** Why a step asks the user again, whatever the session allowed. */
enum class ControlRisk { Send, Pay, Delete, Install, SystemSettings }

/** Why the agent may not act on an app's window at all. */
enum class ControlRefusal { Luna, System, Sensitive, Blocked, Secure }

/**
 * The rules for what the agent may touch: apps it never acts in, windows marked secure, and the taps that ask again
 * each time (sending, paying, deleting, installing, and changes in the system's settings).
 */
object PhoneControl4Guard {
    /**
     * The system's own windows: the notification shade and quick settings (where Luna's own questions are answered),
     * permission prompts, the lock screen. The agent never taps there, so it can never answer its own question.
     */
    val SYSTEM_APPS: Set<String> = setOf(
        "com.android.systemui",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.keyguard",
        "com.android.credentialmanager",
        "com.google.android.gms.auth",
    )

    /** App installers: every tap there asks (installing). */
    val INSTALLERS: Set<String> = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.vending",
        "com.sec.android.app.samsungapps",
        "com.samsung.android.packageinstaller",
        "org.fdroid.fdroid",
    )

    /** The system's settings app: every tap there asks. */
    val SETTINGS_APPS: Set<String> = setOf("com.android.settings", "com.samsung.android.settings", "com.android.settings.intelligence")

    /**
     * Whether the agent may act in [app]'s window: never Luna's own ([lunaApp]), the system's ([SYSTEM_APPS]),
     * banking, payment, password and authenticator apps (the notification filter's list), the user's [blocked] apps, or a
     * window marked [secure]. Reading is refused the same way: what can't be touched isn't read either.
     */
    fun refusal(app: String?, lunaApp: String, blocked: Collection<String>, secure: Boolean?): ControlRefusal? {
        val id = app?.lowercase()
        return when {
            id != null && (id == lunaApp.lowercase() || id.startsWith(lunaApp.lowercase() + ":")) -> ControlRefusal.Luna
            id != null && id in SYSTEM_APPS -> ControlRefusal.System
            id != null && blocked.any { it.equals(id, ignoreCase = true) } -> ControlRefusal.Blocked
            id != null && Messages4NoticeFilter.sensitiveApp(id) -> ControlRefusal.Sensitive
            secure == true -> ControlRefusal.Secure
            else -> null
        }
    }

    /** What the agent is told when [refusal] stops it. */
    fun explain(refusal: ControlRefusal, app: String?): String = when (refusal) {
        ControlRefusal.Luna -> "That's Luna's own window: the agent never acts there, so it can't answer its own questions."
        ControlRefusal.System -> "That's the system's own window (notifications, permissions, the lock screen): the agent never acts there."
        ControlRefusal.Sensitive -> "${app ?: "That app"} is a banking, payment, password or authenticator app: the agent never reads or acts there."
        ControlRefusal.Blocked -> "The user keeps ${app ?: "that app"} from screen control."
        ControlRefusal.Secure -> "The window in front is marked secure (it hides itself from screenshots): the agent never reads or acts there."
    }

    /**
     * Whether a step asks again before it runs: a tap on something whose words ([label]) say send, pay, delete or
     * install; any tap in an app installer or the system's settings ([app]); Enter in a field that isn't a search
     * ([fieldLabel]), since Enter sends in a chat.
     */
    fun risk(step: ControlStep, app: String?, label: String?, fieldLabel: String? = null): ControlRisk? {
        val id = app?.lowercase()
        return when (step) {
            is ControlStep.Tap, is ControlStep.Swipe -> when {
                id != null && id in INSTALLERS -> ControlRisk.Install
                label != null && riskOfWords(label) != null -> riskOfWords(label)
                // A swipe in Settings scrolls; only a tap there changes something.
                step is ControlStep.Tap && id != null && id in SETTINGS_APPS -> ControlRisk.SystemSettings
                else -> null
            }
            is ControlStep.Key -> when {
                step.key != ControlKey.Enter -> null
                fieldLabel != null && looksLikeSearch(fieldLabel) -> null
                else -> riskOfWords(fieldLabel.orEmpty()) ?: ControlRisk.Send
            }
            else -> null
        }
    }

    /** The risk [words] (a button's label) carry, in the app's languages. */
    fun riskOfWords(words: String): ControlRisk? {
        val text = splitCamel(words).lowercase()
        // Delete before Send: "Delete and send" is still a delete; Pay before Send: "Send money" is paying.
        return when {
            PAY.any { hasWord(text, it) } -> ControlRisk.Pay
            DELETE.any { hasWord(text, it) } -> ControlRisk.Delete
            INSTALL.any { hasWord(text, it) } -> ControlRisk.Install
            SEND.any { hasWord(text, it) } -> ControlRisk.Send
            else -> null
        }
    }

    fun looksLikeSearch(words: String): Boolean {
        val text = splitCamel(words).lowercase()
        return SEARCH.any { hasWord(text, it) }
    }

    /** `btnSend` as `btn Send`, so a view id's words count as words. */
    private fun splitCamel(s: String): String = buildString(s.length + 4) {
        for (i in s.indices) {
            if (i > 0 && s[i].isUpperCase() && s[i - 1].isLowerCase()) append(' ')
            append(s[i])
        }
    }

    /**
     * [word] in [text] as a word (letters on neither side), or anywhere for words in a script without spaces (CJK). A
     * view id such as `send_button` or `btnSend` counts: `_`, digits and a case change all end a word.
     */
    internal fun hasWord(text: String, word: String): Boolean {
        if (word.any { it.code >= 0x2E80 }) return word in text
        var from = 0
        while (true) {
            val at = text.indexOf(word, from)
            if (at < 0) return false
            val before = if (at == 0) ' ' else text[at - 1]
            val afterIndex = at + word.length
            val after = if (afterIndex >= text.length) ' ' else text[afterIndex]
            if (!before.isLetter() && !after.isLetter()) return true
            from = at + 1
        }
    }

    private val SEND = listOf(
        "send", "post", "reply", "submit", "share", "publish", "tweet", "send now", "forward",
        "senden", "absenden", "antworten", "teilen", "veröffentlichen", "posten",
        "enviar", "responder", "publicar", "compartir", "compartilhar",
        "envoyer", "répondre", "publier", "partager",
        "küldés", "elküld", "küld", "válasz", "megosztás", "közzététel",
        "发送", "发布", "回复", "提交", "分享", "转发",
    )
    private val PAY = listOf(
        "pay", "buy", "purchase", "checkout", "check out", "place order", "order now", "subscribe", "donate", "send money",
        "transfer", "confirm payment", "book now", "rent",
        "bezahlen", "zahlen", "kaufen", "bestellen", "abonnieren", "überweisen", "zahlungspflichtig",
        "pagar", "comprar", "pedir", "suscribir", "assinar", "transferir", "finalizar compra",
        "payer", "acheter", "commander", "s’abonner", "s'abonner", "virement",
        "fizetés", "fizet", "vásárlás", "megvesz", "megrendel", "rendelés", "előfizet", "utalás",
        "支付", "付款", "购买", "下单", "结账", "结算", "订阅", "转账", "充值",
    )
    private val DELETE = listOf(
        "delete", "remove", "erase", "uninstall", "wipe", "clear all", "clear data", "discard", "trash", "factory reset",
        "reset", "block", "unsubscribe", "cancel subscription", "deactivate", "close account",
        "löschen", "entfernen", "deinstallieren", "zurücksetzen", "verwerfen",
        "eliminar", "borrar", "desinstalar", "excluir", "apagar", "remover", "descartar",
        "supprimer", "effacer", "désinstaller", "réinitialiser", "retirer",
        "törlés", "töröl", "eltávolít", "visszaállít", "elvet",
        "删除", "移除", "清除", "卸载", "重置", "注销",
    )
    private val INSTALL = listOf(
        "install", "update", "installieren", "aktualisieren", "instalar", "atualizar", "actualizar",
        "installer", "mettre à jour", "telepítés", "telepít", "frissítés", "安装", "更新",
    )
    private val SEARCH = listOf(
        "search", "find", "query", "url", "address", "suche", "suchen", "buscar", "pesquisar", "rechercher",
        "keresés", "搜索", "查找", "search_src_text", "url_bar",
    )
}
