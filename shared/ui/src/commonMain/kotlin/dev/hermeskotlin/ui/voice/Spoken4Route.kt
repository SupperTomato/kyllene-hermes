package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ModelSwitch
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.voice.Spoken4Routed
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.assistant.VoiceAddressee
import dev.hermeskotlin.ui.assistant.VoiceAddress
import dev.hermeskotlin.ui.assistant.parseVoiceAddress
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import org.koin.mp.KoinPlatform

internal suspend fun spoken4SwitchModel(session: ChatSession, route: Spoken4Routed?): Boolean {
    val model = route?.model ?: return true
    val provider = route.provider ?: session.state.value.provider ?: return false
    if (model.any(Char::isWhitespace) || provider.any(Char::isWhitespace)) return false
    // Respect the standard model switch’s cost confirmation.
    return session.setModel(model, provider) == ModelSwitch.Done
}

/** Resolve the bot the same way the assistant panel resolves its spoken name. */
internal suspend fun spoken4Bot(session: ChatSession, name: String): String? {
    val koin = KoinPlatform.getKoinOrNull() ?: return null
    val connection = koin.getOrNull<GatewayConnection>() ?: return null
    if ((connection.state.value as? ConnectionState.Connected)?.gateway != session.gateway) return null
    val api = koin.getOrNull<BotsApi>() ?: return null
    return try {
        val bots = api.roster().bots.map { VoiceAddressee(it.name, it.label) }
        (parseVoiceAddress("Ask $name", bots) as? VoiceAddress.Bot)?.takeIf { it.rest.isEmpty() }?.profile
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal suspend fun spoken4RouteError(): String = runCatching {
    org.jetbrains.compose.resources.getString(Res.string.spoken4_prefix_failed)
}.getOrElse { "The spoken request’s route could not be opened." }

/** A routed turn owns its bot session until the turn has finished. */
internal suspend fun <T> spoken4WithRoute(
    original: ChatSession,
    route: Spoken4Routed?,
    failure: suspend () -> T,
    use: suspend (ChatSession) -> T,
): T {
    val botName = route?.bot
    val bot = if (botName != null) spoken4Bot(original, botName) ?: return failure() else null
    if (bot == null || bot == original.profile) {
        return if (spoken4SwitchModel(original, route)) use(original) else failure()
    }
    val koin = KoinPlatform.getKoinOrNull() ?: return failure()
    val connection = koin.getOrNull<GatewayConnection>() ?: return failure()
    val sessions = koin.getOrNull<SessionsApi>() ?: return failure()
    val bots = koin.getOrNull<BotsApi>() ?: return failure()
    val context = currentCoroutineContext()
    val scope = CoroutineScope(context + SupervisorJob(context[Job]))
    try {
        val id = bots.botChat(bot)?.openId ?: bots.startBotChat(bot)
        val chat = ChatSession(original.gateway, id, null, connection, sessions, scope, bot).also { it.start() }
        if (!spoken4SwitchModel(chat, route)) return failure()
        return use(chat)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return failure()
    } finally {
        scope.cancel()
    }
}
