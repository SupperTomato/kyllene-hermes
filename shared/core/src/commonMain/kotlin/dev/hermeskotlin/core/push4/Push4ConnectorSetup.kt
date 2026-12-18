package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.gateway.GatewayUrl

/** How one profile stands with the connector's push, as Settings shows it. */
data class Push4ProfilePairing(
    val profile: String,
    /** Paired with this phone's install key. */
    val ours: Boolean = false,
    /** Paired with another key: another app (the official one, say) gets this profile's pushes now. */
    val other: Boolean = false,
    /** That other pairing is the operator's (config.yaml or the environment): only they can change it. */
    val operatorSet: Boolean = false,
    /** Why its status couldn't be read; null when it was. */
    val error: String? = null,
)

/** The connector's push on one gateway, profile by profile; [missing] when the connector isn't there. */
data class Push4ConnectorState(
    val profiles: List<Push4ProfilePairing> = emptyList(),
    val missing: Boolean = false,
    /** This phone's install id there (what the relay checks), once it made a key for the gateway. */
    val installId: String? = null,
    val relayUrl: String? = null,
) {
    val paired: Boolean get() = profiles.any { it.ours }

    /** The profiles another app gets the pushes of: pairing replaces those only once the user said so. */
    val taken: List<Push4ProfilePairing> get() = profiles.filter { it.other }
}

/** What a pairing did, profile by profile. */
data class Push4PairOutcome(
    val paired: List<String> = emptyList(),
    /** Paired elsewhere and left as they were: the user hasn't agreed to replace them. */
    val skipped: List<String> = emptyList(),
    /** Couldn't be paired, with why. */
    val failed: Map<String, String> = emptyMap(),
    val missing: Boolean = false,
)

/**
 * Pairs this phone with the official connector's push (R3-0-10): one install key of this phone's own for every
 * profile of a gateway, sent with `POST /pair` together with the relay's URL; the answer's preview key decrypts the
 * pushes' previews. A profile paired with another key (the official app, or anything else) is never replaced unless
 * [pair] is told to: replacing it stops pushes to that app.
 */
class Push4ConnectorSetup(
    private val api: Push4ConnectorPairApi,
    private val store: Push4ConnectorStore,
    private val newKey: () -> String = ::push4NewInstallKey,
) {
    suspend fun state(gateway: GatewayUrl, profiles: List<String>): Push4ConnectorState {
        val keys = store.get(gateway.value)
        val ours = keys?.installId
        val rows = profiles.map { profile ->
            when (val reply = api.status(gateway, profile)) {
                is Push4PairReply.Ok -> {
                    val s = reply.value
                    val mine = s.paired && ours != null && s.installId == ours
                    Push4ProfilePairing(profile, ours = mine, other = s.paired && !mine, operatorSet = s.paired && !mine && s.operatorSet)
                }
                Push4PairReply.Missing -> return Push4ConnectorState(missing = true, installId = ours, relayUrl = keys?.relayUrl)
                Push4PairReply.Conflict -> Push4ProfilePairing(profile, error = "conflict")
                is Push4PairReply.Failed -> Push4ProfilePairing(profile, error = reply.reason)
            }
        }
        return Push4ConnectorState(rows, installId = ours, relayUrl = keys?.relayUrl)
    }

    /**
     * Pairs [profiles] with [relayUrl]. A profile paired with another key is unpaired first only when [replace] names
     * it (and the pairing is the plugin's own: the operator's can't be); else it is [Push4PairOutcome.skipped].
     */
    suspend fun pair(gateway: GatewayUrl, profiles: List<String>, relayUrl: String, replace: Set<String> = emptySet()): Push4PairOutcome {
        val url = relayUrl.trim().trimEnd('/')
        push4RelayUrlProblem(url)?.let { problem -> return Push4PairOutcome(failed = profiles.associateWith { problem }) }
        val kept = store.get(gateway.value)
        val key = kept?.installKey ?: newKey()
        val ours = push4InstallId(key)
        // Saved before the first call: a pairing the gateway took is never left without the key to read it.
        store.put(gateway.value, (kept ?: Push4ConnectorKeys(key)).copy(relayUrl = url))
        val paired = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val failed = mutableMapOf<String, String>()
        var preview = kept?.previewKey
        for (profile in profiles) {
            when (val status = api.status(gateway, profile)) {
                Push4PairReply.Missing -> return Push4PairOutcome(missing = true)
                is Push4PairReply.Ok -> {
                    val s = status.value
                    if (s.paired && s.installId != ours) {
                        if (profile !in replace) {
                            skipped += profile
                            continue
                        }
                        if (s.operatorSet) {
                            failed[profile] = OPERATOR_SET
                            continue
                        }
                        val dropped = api.unpair(gateway, profile)
                        if (dropped !is Push4PairReply.Ok) {
                            failed[profile] = (dropped as? Push4PairReply.Failed)?.reason ?: "Couldn't unpair the other app."
                            continue
                        }
                    }
                }
                else -> Unit
            }
            when (val result = api.pair(gateway, profile, url, key)) {
                is Push4PairReply.Ok -> {
                    paired += profile
                    preview = result.value.previewKey
                }
                Push4PairReply.Conflict -> skipped += profile
                Push4PairReply.Missing -> return Push4PairOutcome(missing = true)
                is Push4PairReply.Failed -> failed[profile] = result.reason
            }
        }
        val before = store.get(gateway.value) ?: Push4ConnectorKeys(key)
        store.put(gateway.value, before.copy(previewKey = preview, relayUrl = url, profiles = (before.profiles + paired).distinct()))
        return Push4PairOutcome(paired, skipped, failed)
    }

    /** Unpairs every profile this phone paired (only those still paired with its key), and forgets the keys. */
    suspend fun unpair(gateway: GatewayUrl, profiles: List<String>): Push4PairOutcome {
        val keys = store.get(gateway.value) ?: return Push4PairOutcome()
        val failed = mutableMapOf<String, String>()
        val done = mutableListOf<String>()
        for (profile in (profiles + keys.profiles).distinct()) {
            val status = api.status(gateway, profile)
            if (status is Push4PairReply.Ok && status.value.paired && status.value.installId == keys.installId) {
                when (val result = api.unpair(gateway, profile)) {
                    is Push4PairReply.Ok -> done += profile
                    is Push4PairReply.Failed -> failed[profile] = result.reason
                    else -> failed[profile] = "Couldn't unpair."
                }
            }
        }
        if (failed.isEmpty()) store.forget(gateway.value) else store.put(gateway.value, keys.copy(profiles = keys.profiles - done.toSet()))
        return Push4PairOutcome(paired = done, failed = failed)
    }

    /** This phone's install id for [gateway], making its key now if there is none yet (for the relay's command). */
    suspend fun installId(gateway: GatewayUrl): String {
        val kept = store.get(gateway.value)
        if (kept != null) return kept.installId
        val made = Push4ConnectorKeys(newKey())
        store.put(gateway.value, made)
        return made.installId
    }

    companion object {
        const val OPERATOR_SET = "Paired in the gateway's own settings: only its operator can change it."
    }
}

/**
 * The command that starts Luna's relay on the gateway's computer (server-patches/port4-push4/luna_push_relay.py):
 * it accepts only [installId]'s pushes and hands them to [target], this phone's ntfy topic or UnifiedPush endpoint.
 */
fun push4RelayCommand(installId: String, target: String): String =
    "python3 luna_push_relay.py --install-id $installId --target '${target.replace("'", "")}'"
