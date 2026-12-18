package dev.hermeskotlin.core.botscreen

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.rpc.JsonRpcClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Whether the connected gateway has a bot's screen to offer. */
enum class BotScreenAvailability {
    /** It answers `display.*`: the entry shows, and the pane says what the host still lacks, if anything. */
    Offered,

    /** It answers "method not found": too old for the bot's screen. The entry stays hidden. */
    Missing,

    /** Not known yet: not connected, or the question failed. The entry stays hidden. */
    Unknown,
}

/**
 * Asks the connected gateway once per connection whether it has `display.*` (one `display.status` of the launch
 * profile: a read with no side effect), so the bot's screen's entries show only where it exists.
 */
class BotScreenOffer(private val connection: GatewayConnection) {
    private val lock = Mutex()
    private var askedOn: JsonRpcClient? = null
    private var answer = BotScreenAvailability.Unknown

    /** The availability on the current connection, asking the gateway the first time on each connection. */
    suspend fun check(): BotScreenAvailability = lock.withLock {
        val client = (connection.state.value as? ConnectionState.Connected)?.client ?: return@withLock BotScreenAvailability.Unknown
        if (askedOn === client && answer != BotScreenAvailability.Unknown) return@withLock answer
        answer = try {
            if (DisplayApi(connection).status(null) == null) BotScreenAvailability.Missing else BotScreenAvailability.Offered
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The gateway answered with an error of its own (`display.status` failing on this host) or the link went:
            // it does have the methods in the first case, but there's nothing to show until it answers.
            BotScreenAvailability.Unknown
        }
        askedOn = client
        answer
    }
}
