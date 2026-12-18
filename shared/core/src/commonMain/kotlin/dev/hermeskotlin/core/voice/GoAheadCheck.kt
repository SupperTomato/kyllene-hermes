package dev.hermeskotlin.core.voice

/*
 * The go-ahead before a spoken request with real-world effects (R4-3-1). The idea is Hermes-Voice's approvals
 * (Cosmekaili-creator/Hermes-Voice @edf8685, PolyForm-Noncommercial: behaviour reimplemented, nothing copied): a
 * request that would send, book, buy, delete, post or change something isn't handed to Hermes until the user says
 * yes. This is the phone's own backstop: a clause that starts with such a verb, in English, French or Spanish, after
 * the polite words people put first ("could you", "s'il te plaît", "por favor"). Requests about the user themself
 * ("tell me", "remind me", "show me") don't count.
 */
object GoAheadCheck {
    /** A replacement phrase must not hide the leading verb of the actual spoken request. */
    fun needsConfirmation(original: String, route: Spoken4Routed?): Boolean {
        if (effect(original) != null) return true
        route ?: return false
        return effect(route.text) != null || effect(route.text.removePrefix(route.rule.text.trim()).trimStart()) != null
    }

    /**
     * The verb that makes [said] a request with effects, as said (for the card: "send"), or null when none of its
     * clauses starts with one.
     */
    fun effect(said: String): String? {
        val text = said.lowercase().replace('’', '\'')
        for (clause in CLAUSES.split(text)) {
            val words = WORD.findAll(clause).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()
            val start = politeEnd(words)
            val verb = words.getOrNull(start) ?: continue
            val next = words.getOrNull(start + 1)
            if (next != null && (verb to next) in ABOUT_ME) continue
            if (verb == "e" && next == "mail") return "e-mail"
            if (verb in VERBS) return verb
            // "Turn off the lights", "switch on", "shut down", "éteins", "apaga".
            if (verb in PHRASAL && next in PHRASAL_PARTS) return "$verb $next"
        }
        return null
    }

    /** Where the request's own verb starts in [words], past the polite words before it. */
    private fun politeEnd(words: List<String>): Int {
        var i = 0
        loop@ while (i < words.size) {
            for (lead in POLITE) {
                if (lead.size <= words.size - i && lead.indices.all { words[i + it] == lead[it] }) {
                    i += lead.size
                    continue@loop
                }
            }
            break
        }
        return i
    }

    private val WORD = Regex("""[\p{L}\p{N}']+""")

    /** Clause breaks: punctuation, and "and", "then" and their French and Spanish words between clauses. */
    private val CLAUSES = Regex("""[.;!?\n,:]+|\s(?:and then|and|then|after that|et puis|puis|ensuite|et|y luego|luego|después|y)\s""")

    private val POLITE: List<List<String>> = listOf(
        "hey hermes", "ok hermes", "okay hermes", "hermes", "hey", "ok", "okay", "please", "pls", "now", "also", "just",
        "can you", "could you", "would you", "will you", "can u", "would you mind", "i want you to", "i need you to",
        "i'd like you to", "id like you to", "i would like you to", "go ahead and", "quickly", "kindly", "then",
        "s'il te plaît", "s'il vous plaît", "stp", "svp", "peux tu", "peux-tu", "pourrais tu", "pourrais-tu", "tu peux",
        "est ce que tu peux", "je veux que tu", "j'aimerais que tu", "maintenant", "aussi", "alors",
        "por favor", "puedes", "podrías", "podrias", "quiero que", "necesito que", "ahora", "también", "tambien", "oye",
    ).sortedByDescending { it.length }.map { lead -> lead.split(' ', '-').filter { it.isNotEmpty() } }

    /** "Tell me", "remind me": about the user themself, never an effect elsewhere. */
    private val ABOUT_ME: Set<Pair<String, String>> = setOf(
        "tell" to "me", "remind" to "me", "show" to "me", "read" to "me", "give" to "me", "let" to "me",
        "dis" to "moi", "rappelle" to "moi", "montre" to "moi", "lis" to "moi",
        "tell" to "us", "text" to "summary",
    )

    private val VERBS: Set<String> = setOf(
        // English
        "send", "text", "message", "email", "mail", "notify", "ping", "tell", "add", "disable", "enable", "reset", "reply", "respond", "forward", "post", "tweet", "publish",
        "share", "upload", "book", "reserve", "schedule", "reschedule", "buy", "order", "purchase", "pay", "transfer",
        "donate", "subscribe", "unsubscribe", "cancel", "delete", "remove", "erase", "wipe", "uninstall", "change",
        "update", "edit", "modify", "rename", "move", "call", "dial", "invite", "accept", "decline", "approve", "sign",
        "submit", "deploy", "push", "merge", "commit", "restart", "reboot", "kill", "install", "upgrade", "lock",
        "unlock", "archive", "unfollow", "block", "unblock", "rsvp", "venmo", "dm", "whatsapp",
        // French
        "envoie", "envoyer", "envoyez", "écris", "réponds", "répondre", "transfère", "transférer", "publie", "publier",
        "poste", "poster", "partage", "partager", "réserve", "réserver", "commande", "commander", "achète", "acheter",
        "paie", "paye", "payer", "supprime", "supprimer", "efface", "effacer", "annule", "annuler", "modifie",
        "modifier", "renomme", "déplace", "appelle", "appeler", "éteins", "allume", "installe", "désinstalle",
        "redémarre", "planifie", "programme", "invite", "accepte", "refuse", "signe", "verrouille", "déverrouille",
        // Spanish
        "envía", "envia", "envíale", "enviale", "enviar", "manda", "mándale", "mandale", "responde", "contesta",
        "reenvía", "reenvia", "publica", "comparte", "reserva", "compra", "comprar", "reserves", "pide", "paga", "transfiere", "dona", "borra",
        "elimina", "cancela", "cambia", "modifica", "actualiza", "renombra", "mueve", "llama", "llámale", "apaga",
        "enciende", "instala", "desinstala", "reinicia", "programa", "invita", "acepta", "rechaza", "firma", "bloquea",
        "desbloquea",
    )

    /** Verbs that only change something with their particle: "turn off", "switch on", "shut down". */
    private val PHRASAL = setOf("turn", "switch", "shut", "sign", "log", "top", "set")
    private val PHRASAL_PARTS = setOf("on", "off", "down", "up", "out")
}
