package dev.hermeskotlin.ui.rooms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.rooms.DESKTOP_MAX_MESSAGES
import dev.hermeskotlin.core.rooms.DESKTOP_MAX_ROUNDS
import dev.hermeskotlin.core.rooms.DESKTOP_ROOMS_KEY
import dev.hermeskotlin.core.rooms.DesktopDriveExit
import dev.hermeskotlin.core.rooms.DesktopDriveListener
import dev.hermeskotlin.core.rooms.DesktopEngineMember
import dev.hermeskotlin.core.rooms.DesktopNoCas
import dev.hermeskotlin.core.rooms.DesktopRoom
import dev.hermeskotlin.core.rooms.DesktopRoomNotice
import dev.hermeskotlin.core.rooms.DesktopRoomPort
import dev.hermeskotlin.core.rooms.DesktopRoomRunner
import dev.hermeskotlin.core.rooms.desktopEntries
import dev.hermeskotlin.core.rooms.normalizeDesktopEnvelope
import dev.hermeskotlin.core.rooms.parseDesktopRooms
import dev.hermeskotlin.core.rpc.RpcException
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The runner's calls over the open gateway connection. */
class GatewayDesktopRoomPort(private val connection: GatewayConnection) : DesktopRoomPort {
    override suspend fun call(method: String, params: JsonObject, timeoutMs: Long) =
        ((connection.state.value as? ConnectionState.Connected)?.client ?: throw RpcException(0, "Not connected to the gateway."))
            .request(method, params, timeoutMs)
}

/** This gateway's bots as room members: Bot Mode title and display name, so names read as Desktop shows them. */
internal fun desktopRoster(bots: List<Bot>): List<DesktopEngineMember> = bots.map { bot ->
    DesktopEngineMember(
        name = bot.name,
        title = (bot.metaBlock["title"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() },
        displayName = bot.displayName?.takeIf { it.isNotBlank() },
    )
}

/**
 * Taking part in one Desktop room from here (rooms-bots): the user's message goes into the mirror and this app runs
 * the members' rounds with Desktop's prompt ([DesktopRoomRunner]). [room] is what shows: the newest mirror this app
 * wrote, until a roster read brings one at least as new.
 */
class DesktopRoomTakePart internal constructor(private val runner: DesktopRoomRunner, private val scope: CoroutineScope, private val key: String) {
    private var written by mutableStateOf<DesktopRoom?>(null)
    var progress by mutableStateOf<Pair<String, Int>?>(null)
        private set
    var job by mutableStateOf<Job?>(null)
        private set
    val notices = mutableStateListOf<DesktopRoomNotice>()
    var ended by mutableStateOf<DesktopDriveExit?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var noCas by mutableStateOf(false)
        private set

    val running: Boolean get() = job?.isActive == true

    /** [synced] (from the roster) or what this app wrote last, whichever is newer. */
    fun room(synced: DesktopRoom): DesktopRoom = written?.takeIf { it.revision >= synced.revision } ?: synced

    fun send(room: DesktopRoom, text: String, roster: List<DesktopEngineMember>) {
        if (running) return
        val roomId = room.roomId ?: room.key.substringAfter(':')
        notices.clear()
        ended = null
        problem = null
        job = scope.launch {
            try {
                // Carry on the newest thread, so each member's room session keeps its context.
                val thread = runCatching { runner.readMirror() }.getOrNull()?.envelope?.let { env ->
                    env.rooms[room.key]?.let { desktopEntries(it).lastOrNull()?.thread?.takeIf { t -> t != "legacy" } }
                }
                val result = runner.drive(roomId, thread, text, roster, object : DesktopDriveListener {
                    override fun progress(member: String?, round: Int) { progress = member?.let { it to round } }
                    override fun written(mirror: JsonObject) {
                        written = parseDesktopRooms(JsonObject(mapOf(DESKTOP_ROOMS_KEY to normalizeDesktopEnvelope(mirror).toJson()))).firstOrNull { it.key == key }
                    }
                    override fun notice(notice: DesktopRoomNotice) { notices += notice }
                })
                ended = result.exit
            } catch (e: CancellationException) {
                throw e
            } catch (e: DesktopNoCas) {
                noCas = true
            } catch (e: Exception) {
                problem = e.message ?: ""
            } finally {
                progress = null
            }
        }
    }

    fun stop() {
        scope.launch { runner.stop() }
    }

    /** The room closed mid-drive: its scope goes, so the member at work is interrupted on a scope of its own. */
    internal fun abandon() {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { runner.stop() }
    }
}

/** The room's take-part state, or null where there is no gateway connection to run it over. */
@Composable
internal fun rememberDesktopRoomTakePart(room: DesktopRoom): DesktopRoomTakePart? {
    val connection = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GatewayConnection>() }.getOrNull() } ?: return null
    val scope = rememberCoroutineScope()
    val takePart = remember(room.key) { DesktopRoomTakePart(DesktopRoomRunner(GatewayDesktopRoomPort(connection)), scope, room.key) }
    // Leaving the room stops its drive: the members' turns run only while it is open.
    DisposableEffect(takePart) { onDispose { if (takePart.running) takePart.abandon() } }
    return takePart
}

/** The composer under a Desktop room: what it costs, who's answering, Stop, and what happened. */
@Composable
internal fun DesktopRoomComposer(takePart: DesktopRoomTakePart, room: DesktopRoom, bots: List<Bot>) {
    val prompt = rememberTextFieldState()
    val roster = remember(bots) { desktopRoster(bots) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        takePart.notices.forEach { Text(desktopNoticeText(it), style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
        when {
            takePart.noCas -> Text(stringResource(Res.string.desktoprooms_no_cas), style = Theme[typography][caption], color = Theme[colors][warning])
            takePart.problem != null -> Text(listOf(stringResource(Res.string.desktoprooms_failed), takePart.problem.orEmpty()).joinToString(" ").trim(), style = Theme[typography][caption], color = Theme[colors][danger])
            takePart.ended == DesktopDriveExit.Capped -> Text(stringResource(Res.string.desktoprooms_capped), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            takePart.ended == DesktopDriveExit.Stopped -> Text(stringResource(Res.string.desktoprooms_stopped), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        takePart.progress?.let { (member, round) ->
            Text(stringResource(Res.string.desktoprooms_answering, member, round, DESKTOP_MAX_ROUNDS), style = Theme[typography][caption], color = Theme[colors][textSecondary])
        }
        if (!takePart.noCas) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(state = prompt, modifier = Modifier.weight(1f), placeholder = stringResource(Res.string.desktoprooms_hint), singleLine = false, maxLines = 5, enabled = !takePart.running)
                if (takePart.running) {
                    Button(stringResource(Res.string.desktoprooms_stop), onClick = takePart::stop, variant = ButtonVariant.Danger, size = ButtonSize.Small)
                } else {
                    Button(stringResource(Res.string.desktoprooms_send), enabled = prompt.text.isNotBlank(), size = ButtonSize.Small, onClick = {
                        takePart.send(room, prompt.text.toString(), roster)
                        prompt.clearText()
                    })
                }
            }
            Text(stringResource(Res.string.desktoprooms_cost, room.members.size, DESKTOP_MAX_ROUNDS, DESKTOP_MAX_MESSAGES), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

@Composable
private fun desktopNoticeText(notice: DesktopRoomNotice): String = when (notice) {
    is DesktopRoomNotice.NotHere -> stringResource(Res.string.desktoprooms_not_here, notice.member)
    is DesktopRoomNotice.Busy -> stringResource(Res.string.desktoprooms_busy, notice.member)
    is DesktopRoomNotice.Failed -> stringResource(Res.string.desktoprooms_member_failed, notice.member, notice.error)
    is DesktopRoomNotice.Slow -> stringResource(Res.string.desktoprooms_slow, notice.member)
}
