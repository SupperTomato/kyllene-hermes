package dev.hermeskotlin.core.messages4

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * What the agent gets of a message while its text is kept from the model (R3-32-12, after Phone-Senses'
 * `share_message_text` and its parsers, MIT): facts drawn from the text on the phone, never the text. How long it is,
 * whether it holds a link or a one-time code, the money amounts in it, what kind of message it looks like (a bill, a
 * delivery, an appointment, a payment) and a scam risk with its reasons.
 */
object Messages4Facts {
    private val LINK = Regex("(?:https?://|www\\.)\\S+|\\b[a-z0-9-]+\\.(?:com|net|org|io|ly|co|xyz|top|info|me|app|link|click)(?:/\\S*)?\\b", RegexOption.IGNORE_CASE)
    private val AMOUNT = Regex(
        "(?:[€£$¥₹]|\\b(?:usd|eur|gbp|huf|rs\\.?|inr|cny|brl|r\\$))\\s?\\d[\\d,. ]*\\d|\\d[\\d,. ]*\\d?\\s?(?:€|£|\\$|ft|huf|eur|usd|gbp|元|kr)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val KINDS: List<Pair<String, Regex>> = listOf(
        "bill" to Regex("\\b(?:bill|invoice|due|overdue|statement|rechnung|fällig|facture|échéance|factura|vencimiento|fatura|vencimento|számla|esedékes)\\b|账单|到期", RegexOption.IGNORE_CASE),
        "delivery" to Regex("\\b(?:deliver\\w*|parcel|package|shipment|shipped|courier|tracking|out for delivery|paket|lieferung|colis|livraison|paquete|envío|entrega|encomenda|csomag|kézbesít\\w*)\\b|快递|包裹|派送", RegexOption.IGNORE_CASE),
        "appointment" to Regex("\\b(?:appointment|meeting|reservation|booking|booked|reminder|termin|rendez-vous|rdv|cita|reserva|consulta|időpont|foglalás)\\b|预约|会议", RegexOption.IGNORE_CASE),
        "payment" to Regex("\\b(?:paid|payment|charged|debited|credited|refund|transfer|zahlung|paiement|pago|pagamento|fizetés|átutalás)\\b|支付|付款|转账|退款", RegexOption.IGNORE_CASE),
    )

    private val URGENT = Regex("\\b(?:urgent|immediately|within 24 hours|act now|final notice|suspended|locked|blocked|verify your account|last chance|dringend|sofort|gesperrt|urgent|immédiatement|bloqué|urgente|inmediatamente|bloqueada|imediatamente|bloqueado|sürgős|azonnal|letiltva)\\b|紧急|立即|冻结", RegexOption.IGNORE_CASE)
    private val ASKS_SECRET = Regex("\\b(?:share (?:the |your )?(?:code|otp|pin|password)|send (?:me )?(?:the |your )?(?:code|otp|pin)|give (?:me )?(?:the |your )?code|tell (?:me )?(?:the |your )?code|password|bank details|card details|gift ?card)\\b|告诉.*验证码|发送.*验证码", RegexOption.IGNORE_CASE)
    private val PRIZE = Regex("\\b(?:won|winner|prize|lottery|congratulations|claim (?:your|now)|free gift|gewonnen|gagné|ganado|ganhou|nyert)\\b|中奖", RegexOption.IGNORE_CASE)

    /** The facts of [text] from [sender] (a number or a name), for the agent in place of the text. */
    fun of(text: String, sender: String? = null): JsonObject {
        val amounts = AMOUNT.findAll(text).map { it.value.trim() }.distinct().take(MAX_AMOUNTS).toList()
        val kinds = KINDS.filter { (_, r) -> r.containsMatchIn(text) }.map { it.first }
        val link = LINK.containsMatchIn(text)
        val code = Messages4Otp.hasCode(text)
        val reasons = scamReasons(text, sender, link, amounts.isNotEmpty())
        val risk = when {
            reasons.size >= 2 || "asks for a code or password" in reasons -> "high"
            reasons.size == 1 -> "medium"
            else -> "low"
        }
        return buildJsonObject {
            put("text_hidden", true)
            put("length", text.length)
            put("has_link", link)
            put("has_code", code)
            if (amounts.isNotEmpty()) putJsonArray("amounts") { amounts.forEach { add(JsonPrimitive(it)) } }
            if (kinds.isNotEmpty()) putJsonArray("looks_like") { kinds.forEach { add(JsonPrimitive(it)) } }
            put("scam_risk", risk)
            if (reasons.isNotEmpty()) putJsonArray("scam_reasons") { reasons.forEach { add(JsonPrimitive(it)) } }
        }
    }

    private fun scamReasons(text: String, sender: String?, link: Boolean, money: Boolean): List<String> = buildList {
        if (ASKS_SECRET.containsMatchIn(text)) add("asks for a code or password")
        if (URGENT.containsMatchIn(text) && (link || money)) add("urgent, with a link or money")
        if (PRIZE.containsMatchIn(text)) add("promises a prize")
        if (link && sender != null && sender.any { it.isDigit() } && sender.filter { it.isDigit() }.length >= 10 && !sender.trim().startsWith("+")) {
            add("a link from an unknown long number")
        }
    }

    private const val MAX_AMOUNTS = 5
}
