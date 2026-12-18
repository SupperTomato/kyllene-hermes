package dev.hermeskotlin.core.push4

import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.inbox.InboxRun
import dev.hermeskotlin.core.notify3.Notify3GatewayInbox
import dev.hermeskotlin.core.notify3.Notify3InboxPage
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * One report of the gateway's own Inbox, read from [profile]'s Inbox: [run] keeps that profile as its bot. [profile]
 * is null when the Inbox was read without naming one (the roster couldn't be read, or there is one profile): the call
 * that marks it read then names none either, as before.
 */
data class Push4ProfileRun(val run: InboxRun, val profile: String?, val sessionId: String, val unread: Boolean)

/**
 * What one look at every profile's Inbox found: the reports of all of them, newest first, and why each profile that
 * couldn't be read wasn't ([errors], by profile), while the others still list.
 */
data class Push4InboxRead(
    val runs: List<Push4ProfileRun>,
    val errors: Map<String, String> = emptyMap(),
    /** The profiles read (or tried), in the roster's order. */
    val profiles: List<String> = emptyList(),
)

/**
 * The gateway's own Inbox read for every bot profile (R4-4-2): `inbox.list` takes a `profile` (Hermes
 * `InboxListParams` extends `ProfileParams`), so the roster's profiles are each read over the one socket and merged
 * newest first, each report keeping its real bot. With one profile, or when the roster can't be read, it is the one
 * call without a profile the app always made. Never reads more profiles than the roster has.
 */
class Push4ProfileInbox(
    /** `inbox.list` for a profile (null: the launch profile, no `profile` sent); null when there is no Inbox. */
    private val list: suspend (limit: Int, profile: String?) -> Notify3InboxPage?,
    /** The gateway's profile names, or null when they couldn't be read. */
    private val roster: suspend () -> List<String>?,
    /** Whether the gateway may still have the Inbox (it hasn't said it doesn't know the method). */
    private val supported: () -> Boolean = { true },
) {
    constructor(inbox: Notify3GatewayInbox, roster: suspend () -> List<String>?) :
        this({ limit, profile -> inbox.list(limit, profile) }, roster, { inbox.supported })

    /** Null when not connected or the gateway has no Inbox. Throws only when every profile failed. */
    suspend fun read(limit: Int): Push4InboxRead? {
        val names = try {
            roster()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val profiles = names.orEmpty().filter { PROFILE.matches(it) }.distinct().take(MAX_PROFILES)
        if (profiles.size <= 1) {
            val page = list(limit, null) ?: return null
            val bot = profiles.singleOrNull() ?: Notify3InboxItemBot
            return Push4InboxRead(runsOf(page, bot, null), profiles = listOf(bot))
        }
        val pages: List<Pair<String, Result<Notify3InboxPage?>>> = coroutineScope {
            profiles.map { profile ->
                async {
                    profile to try {
                        Result.success(list(limit, profile))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            }.awaitAll()
        }
        // The gateway doesn't know the method: no Inbox at all, whichever profile said so.
        if (!supported() || pages.any { it.second.isSuccess && it.second.getOrNull() == null }) return null
        val failed = pages.filter { it.second.isFailure }
        if (failed.size == pages.size) throw failed.first().second.exceptionOrNull()!!
        val runs = pages.flatMap { (profile, page) -> page.getOrNull()?.let { runsOf(it, profile, profile) }.orEmpty() }
            .sortedByDescending { it.run.at }
        val errors = failed.associate { (profile, result) ->
            profile to (result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }?.take(MAX_ERROR) ?: UNREADABLE)
        }
        return Push4InboxRead(runs, errors, profiles)
    }

    private fun runsOf(page: Notify3InboxPage, bot: String, profile: String?): List<Push4ProfileRun> =
        page.items.map { Push4ProfileRun(it.asRun(bot), profile, it.sessionId, it.unread) }

    companion object {
        /** The most profiles read in one look: a gateway with more lists the first ones the roster names. */
        const val MAX_PROFILES = 24
        private const val MAX_ERROR = 160
        const val UNREADABLE = "Couldn't read this bot's Inbox."
        private val Notify3InboxItemBot = dev.hermeskotlin.core.notify3.Notify3InboxItem.GATEWAY_INBOX_BOT
        private val PROFILE = Regex("^[A-Za-z0-9_.-]{1,64}$")
    }
}

/**
 * The gateway's profile names for [Push4ProfileInbox], read with `profiles.list` once per connection and again after
 * [TTL_MS], so reading the Inbox costs no extra call each look.
 */
class Push4InboxRoster(private val connection: GatewayConnection, private val now: () -> Long = { getTimeMillis() }) {
    private var client: Any? = null
    private var at = 0L
    private var names: List<String>? = null

    suspend fun names(): List<String>? {
        val current = (connection.state.value as? ConnectionState.Connected)?.client ?: return null
        if (current === client && names != null && now() - at < TTL_MS) return names
        val read = try {
            BotsApi(connection).roster().bots.map { it.name }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        client = current
        at = now()
        names = read
        return read
    }

    companion object {
        const val TTL_MS = 5 * 60_000L
    }
}
