package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.rooms.ROOM_BOT_ROUNDS_CHOICES
import dev.hermeskotlin.core.rooms.ROOM_BOT_ROUNDS_OFF
import kotlinx.serialization.Serializable

/**
 * Several bots at once (rooms-bots, round 3): one value at the end of [AppSettings] (`roomsBots`). What spends paid
 * turns by itself (bot rounds) is off until the user turns it on per room; what only shows in the chat is on.
 */
@Serializable
data class RoomsBotsSettings(
    /**
     * Max bot rounds per hosted room, by "<gateway>|<room id>": how many rounds one message of the user's may run when
     * bots address each other. Absent is 1 ([ROOM_BOT_ROUNDS_OFF]): only the gateway's own discussion, no follow-ups.
     */
    val roomBotRounds: Map<String, Int> = emptyMap(),
    /** A notice in the open chat when its bot starts using its browser or the computer's screen. */
    val screenUseNotice: Boolean = true,
    /** Bots whose browser or screen use is never told ("Alert when it uses its computer" off), by profile name. */
    val screenUseQuietBots: Set<String> = emptySet(),
    /**
     * Also a phone notification for it, through the notification settings' gate (its own category, quiet hours and
     * the daily cap). Off by default.
     */
    val notifyScreenUse: Boolean = false,
)

/** The key [RoomsBotsSettings.roomBotRounds] keeps [roomId] of [gateway] under. */
fun roomBotRoundsKey(gateway: String, roomId: String): String = "$gateway|$roomId"

/** The room's max bot rounds, 1 (off) unless the user set more. */
fun AppSettings.roomBotRounds(gateway: String, roomId: String): Int =
    roomsBots.roomBotRounds[roomBotRoundsKey(gateway, roomId)]?.coerceIn(ROOM_BOT_ROUNDS_OFF, ROOM_BOT_ROUNDS_CHOICES.last())
        ?: ROOM_BOT_ROUNDS_OFF

/** [AppSettings] with [roomId]'s max bot rounds set to [rounds]; off is kept as no entry. */
fun AppSettings.withRoomBotRounds(gateway: String, roomId: String, rounds: Int): AppSettings {
    val key = roomBotRoundsKey(gateway, roomId)
    val value = rounds.coerceIn(ROOM_BOT_ROUNDS_OFF, ROOM_BOT_ROUNDS_CHOICES.last())
    val next = if (value == ROOM_BOT_ROUNDS_OFF) roomsBots.roomBotRounds - key else roomsBots.roomBotRounds + (key to value)
    // A deleted room's entry would stay forever: keep the newest few dozen.
    return copy(roomsBots = roomsBots.copy(roomBotRounds = next.entries.toList().takeLast(MAX_ROOM_ROUNDS_KEPT).associate { it.key to it.value }))
}

/** Whether [bot]'s browser or screen use is told in its chat; the launch profile (null) is kept as "". */
fun AppSettings.screenUseTold(bot: String?): Boolean =
    roomsBots.screenUseNotice && bot.orEmpty() !in roomsBots.screenUseQuietBots

/** [AppSettings] with [bot]'s screen-use notices off ([quiet]) or back on. */
fun AppSettings.withScreenUseQuiet(bot: String?, quiet: Boolean): AppSettings {
    val key = bot.orEmpty()
    val set = if (quiet) roomsBots.screenUseQuietBots + key else roomsBots.screenUseQuietBots - key
    return copy(roomsBots = roomsBots.copy(screenUseQuietBots = set))
}

private const val MAX_ROOM_ROUNDS_KEPT = 64
