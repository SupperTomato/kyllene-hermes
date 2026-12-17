package dev.hermeskotlin.ui.rooms

import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.rooms.ROOM_BOT_ROUNDS_OFF
import dev.hermeskotlin.core.rooms.ROOM_MEMBER_RANGE
import dev.hermeskotlin.core.rooms.RoomAttachment
import dev.hermeskotlin.core.rooms.RoomBotRounds
import dev.hermeskotlin.core.rooms.RoomContext
import dev.hermeskotlin.core.rooms.RoomControlRefusal
import dev.hermeskotlin.core.rooms.RoomControlsApi
import dev.hermeskotlin.core.rooms.RoomDownload
import dev.hermeskotlin.core.rooms.RoomEvent
import dev.hermeskotlin.core.rooms.RoomPendingAction
import dev.hermeskotlin.core.rooms.RoomRouting
import dev.hermeskotlin.core.rooms.RoomState
import dev.hermeskotlin.core.rooms.RoomsApi
import dev.hermeskotlin.core.rooms.roomBotRound
import dev.hermeskotlin.core.rooms.roomControlRefusal
import dev.hermeskotlin.core.rooms.roomMemberEdit
import dev.hermeskotlin.core.rooms.roomPausedDiscussion
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.roomBotRounds
import dev.hermeskotlin.core.settings.withRoomBotRounds
import dev.hermeskotlin.ui.inbox.Words
import dev.hermeskotlin.ui.inbox.words
import dev.hermeskotlin.ui.inbox.wordsThen
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * What an open room shows of rooms-bots' controls: its bot rounds, its settings, Continue at the round limit, and
 * which of the gateway's room controls it has (a control the gateway lacks never shows).
 */
data class RoomExtras(
    /** The room's max bot rounds on this device; 1 is off ([ROOM_BOT_ROUNDS_OFF]). */
    val maxRounds: Int = ROOM_BOT_ROUNDS_OFF,
    /** The round the newest message's chain has reached ([roomBotRound]); 0 before any message. */
    val round: Int = 0,
    /** The room's purpose, notes and routing, as `groups.state` last said. */
    val context: RoomContext? = null,
    val contextSupported: Boolean = false,
    /** The routing modes the gateway takes. */
    val routingModes: List<String> = RoomRouting.LEGACY,
    /** The discussion Continue would carry on, when the newest one paused at its cap and the gateway can. */
    val pausedDiscussion: String? = null,
    val discardSupported: Boolean = false,
    val downloadSupported: Boolean = false,
    /** The gateway's member edit method; null when it has none (the Members control hides). */
    val membersMethod: String? = null,
    /** A settings or member change is on its way. */
    val saving: Boolean = false,
)

/** The controls an open room's screen calls; [RoomsBotsRoom] does them. */
interface RoomsBotsActions {
    fun setMaxRounds(rounds: Int)
    fun saveSettings(purpose: String, notes: String, routing: String, leadMemberId: String?)
    fun continueDiscussion()
    fun discard(action: RoomPendingAction)
    fun updateMembers(picked: List<Bot>)

    /** One file of the user's message [eventId], read whole; a failure carries the words to show. */
    suspend fun download(eventId: String, attachment: RoomAttachment): Result<RoomDownload>
}

/**
 * Rooms-bots' part of [RoomsViewModel]: bot-to-bot follow-up rounds (posted only while the room is open, only for
 * discussions that settle while it is, and never past the room's cap), the room's settings, Continue, Discard,
 * downloading a room file and changing its members. Everything that changes the room on the gateway is asked first
 * by the screen; this sends it.
 */
@OptIn(ExperimentalUuidApi::class)
internal class RoomsBotsRoom(
    private val scope: CoroutineScope,
    private val rooms: RoomsApi,
    private val controls: RoomControlsApi,
    private val opened: MutableStateFlow<OpenRoom?>,
    private val gateway: () -> String?,
    private val readSoon: (String) -> Unit,
    private val settings: SettingsStore? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull(),
) : RoomsBotsActions {

    /** The gateway's `groups.*` methods, from its capabilities. */
    private var methods: List<String> = emptyList()

    /** The open room's follow-up chain; a new one for each opening. */
    private var rounds = RoomBotRounds()

    /** Stop was pressed: no follow-up until the user sends again. */
    private var halted = false

    /** Max rounds kept here where no settings store is (tests, previews). */
    private val localRounds = mutableMapOf<String, Int>()

    /** The id of a member edit asked without an answer back, so asking again is the same ask. */
    private var unansweredMembers: Pair<List<String>, String>? = null

    fun capabilities(methods: List<String>) {
        this.methods = methods
        opened.update { it?.copy(extras = it.extras.supported()) }
    }

    /** What a room opening now starts with; the follow-up chain starts over. */
    fun opening(roomId: String): RoomExtras {
        rounds = RoomBotRounds()
        halted = false
        unansweredMembers = null
        return RoomExtras(maxRounds = maxRounds(roomId)).supported()
    }

    fun userSent() {
        halted = false
    }

    fun stopped() {
        halted = true
    }

    private fun RoomExtras.supported() = copy(
        contextSupported = "groups.context" in methods,
        discardSupported = "groups.discard" in methods,
        downloadSupported = "groups.attachment.download" in methods,
        membersMethod = RoomControlsApi.membersMethod(methods),
        pausedDiscussion = pausedDiscussion.takeIf { "groups.continue" in methods },
    )

    /** After a read of [roomId] through [readThrough]: its extras as now read, and the follow-up it may be owed. */
    fun afterRead(roomId: String, events: List<RoomEvent>, state: RoomState, readThrough: Int) {
        // What was in the log when the room opened is history: only what settles from now on is followed up.
        if (rounds.liveFrom < 0) rounds.liveFrom = readThrough
        if (opened.value?.room?.roomId != roomId) return
        val max = maxRounds(roomId)
        val followUp = rounds.observe(events, state.room.members, max, halted)
        opened.update { open ->
            open?.takeIf { it.room.roomId == roomId }?.copy(extras = open.extras.copy(
                maxRounds = max,
                round = roomBotRound(events),
                context = state.context ?: open.extras.context,
                routingModes = state.driverStatus?.routingModes?.takeIf { it.isNotEmpty() } ?: RoomRouting.LEGACY,
                pausedDiscussion = roomPausedDiscussion(events),
            ).supported()) ?: open
        }
        if (followUp != null) postFollowUp(roomId, followUp)
    }

    private fun postFollowUp(roomId: String, text: String) {
        scope.launch {
            try {
                rooms.send(roomId, text, MAIN_THREAD, newId("followup"))
                readSoon(roomId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(roomId, wordsThen(Res.string.roomsbots_followup_failed, e.message))
            }
        }
    }

    private fun maxRounds(roomId: String): Int {
        val url = gateway() ?: return ROOM_BOT_ROUNDS_OFF
        val stored = settings?.settings?.value
        return stored?.roomBotRounds(url, roomId) ?: localRounds[roomId] ?: ROOM_BOT_ROUNDS_OFF
    }

    override fun setMaxRounds(rounds: Int) {
        val open = opened.value ?: return
        val roomId = open.room.roomId
        val url = gateway() ?: return
        val store = settings
        if (store != null) store.update { it.withRoomBotRounds(url, roomId, rounds) } else localRounds[roomId] = rounds
        opened.update { it?.takeIf { it.room.roomId == roomId }?.copy(extras = it.extras.copy(maxRounds = maxRounds(roomId))) ?: it }
    }

    override fun saveSettings(purpose: String, notes: String, routing: String, leadMemberId: String?) {
        val open = opened.value ?: return
        val roomId = open.room.roomId
        val current = open.extras.context ?: RoomContext()
        // Routing goes only when it changed, so a client can't switch a room's routing back by saving its notes.
        val lead = leadMemberId?.takeIf { routing == RoomRouting.LEAD }
        val routingChanged = routing != current.routing || (routing == RoomRouting.LEAD && lead != current.leadMemberId)
        busy(roomId, true)
        scope.launch {
            try {
                val saved = controls.setContext(roomId, newId("context"), purpose.trim(), notes.trim(), routing.takeIf { routingChanged }, lead)
                opened.update { it?.takeIf { it.room.roomId == roomId }?.copy(extras = it.extras.copy(context = saved ?: it.extras.context)) ?: it }
                readSoon(roomId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (roomControlRefusal(e) == RoomControlRefusal.Unsupported) capabilities(methods - "groups.context")
                say(roomId, wordsThen(Res.string.roomsbots_settings_failed, e.message))
            } finally {
                busy(roomId, false)
            }
        }
    }

    override fun continueDiscussion() {
        val open = opened.value ?: return
        val roomId = open.room.roomId
        val discussion = open.extras.pausedDiscussion ?: return
        // Shown gone at once, so a second tap can't ask twice; the next read brings it back if it didn't take.
        opened.update { it?.copy(extras = it.extras.copy(pausedDiscussion = null)) }
        scope.launch {
            try {
                controls.continueDiscussion(roomId, discussion)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (roomControlRefusal(e) == RoomControlRefusal.Unsupported) capabilities(methods - "groups.continue")
                say(roomId, wordsThen(Res.string.roomsbots_continue_failed, e.message))
            } finally {
                readSoon(roomId)
            }
        }
    }

    override fun discard(action: RoomPendingAction) {
        val open = opened.value ?: return
        val roomId = open.room.roomId
        scope.launch {
            try {
                controls.discard(roomId, action)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (roomControlRefusal(e) == RoomControlRefusal.Unsupported) capabilities(methods - "groups.discard")
                say(roomId, wordsThen(Res.string.roomsbots_discard_failed, e.message))
            } finally {
                readSoon(roomId)
            }
        }
    }

    override fun updateMembers(picked: List<Bot>) {
        val open = opened.value ?: return
        val roomId = open.room.roomId
        val method = open.extras.membersMethod ?: return
        if (picked.size !in ROOM_MEMBER_RANGE) {
            say(roomId, words(Res.string.roomsbots_members_range, ROOM_MEMBER_RANGE.first, ROOM_MEMBER_RANGE.last))
            return
        }
        val edit = roomMemberEdit(open.room.members, picked.map { it.name to it.label })
        if (!edit.changes) return
        val ask = edit.members.map { it.memberId }
        val eventId = unansweredMembers?.takeIf { it.first == ask }?.second ?: newId("members")
        unansweredMembers = ask to eventId
        busy(roomId, true)
        scope.launch {
            try {
                val room = controls.updateMembers(method, roomId, eventId, open.room.revision, edit.members)
                unansweredMembers = null
                if (room != null) opened.update { it?.takeIf { it.room.roomId == roomId }?.copy(room = room) ?: it }
                readSoon(roomId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val refusal = roomControlRefusal(e)
                // A known refusal: the ask is answered, and the same picks later are a new ask.
                if (refusal != RoomControlRefusal.Other || (e as? dev.hermeskotlin.core.rpc.RpcException)?.code != 0) unansweredMembers = null
                say(roomId, when (refusal) {
                    RoomControlRefusal.Unsupported -> words(Res.string.roomsbots_members_unsupported).also {
                        capabilities(methods - RoomControlsApi.MEMBERS_UPDATE - RoomControlsApi.SET_MEMBERS)
                    }
                    RoomControlRefusal.Busy -> words(Res.string.roomsbots_members_busy)
                    RoomControlRefusal.Changed -> words(Res.string.roomsbots_members_changed)
                    RoomControlRefusal.Other -> wordsThen(Res.string.roomsbots_members_failed, e.message)
                })
                readSoon(roomId)
            } finally {
                busy(roomId, false)
            }
        }
    }

    override suspend fun download(eventId: String, attachment: RoomAttachment): Result<RoomDownload> {
        val roomId = opened.value?.room?.roomId ?: return Result.failure(IllegalStateException())
        return try {
            Result.success(controls.download(roomId, eventId, attachment.attachmentId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (roomControlRefusal(e) == RoomControlRefusal.Unsupported) capabilities(methods - "groups.attachment.download")
            Result.failure(e)
        }
    }

    private fun busy(roomId: String, on: Boolean) =
        opened.update { it?.takeIf { it.room.roomId == roomId }?.copy(extras = it.extras.copy(saving = on)) ?: it }

    private fun say(roomId: String, message: Words) =
        opened.update { it?.takeIf { it.room.roomId == roomId }?.copy(notice = message) ?: it }

    private fun newId(what: String): String = "$what-${Uuid.random()}"

    private companion object {
        const val MAIN_THREAD = "main"
    }
}
