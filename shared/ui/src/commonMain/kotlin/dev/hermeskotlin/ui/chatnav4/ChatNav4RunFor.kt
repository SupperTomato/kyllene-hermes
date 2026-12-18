package dev.hermeskotlin.ui.chatnav4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.chat.LiveAttention
import dev.hermeskotlin.core.sessions.CRON_SOURCE
import dev.hermeskotlin.core.sessions.LiveSession
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * Who a bot's current run is for (chatnav4, R4-3-10): the roster's running mark and line say whether the bot works for
 * the user, for another bot that asked it, or on a scheduled routine (with the routine's name), from the running
 * session's source and title. The idea is from a Hermes bot dashboard's botActivity (no licence: written afresh).
 */

/** Whom a run is for. */
enum class BotRunFor { User, Bot, Routine }

/** A bot's run as the roster tells it: for whom, and the chat's title (a routine's run is titled after it). */
data class BotRun(val forWhom: BotRunFor, val title: String?)

/** Sessions other bots or the gateway's own machinery start for a bot. */
private val BOT_SOURCES = setOf("bot_room", "bot_relay", "subagent", "agent", "delegate", "kanban", "tool", "acp", "oneshot")

/** Whom a session started from [source] works for: a routine's runs, another bot's asks, else the user. */
fun botRunForSource(source: String?): BotRunFor {
    val s = source?.trim()?.lowercase().orEmpty()
    return when {
        s == CRON_SOURCE -> BotRunFor.Routine
        s in BOT_SOURCES -> BotRunFor.Bot
        else -> BotRunFor.User
    }
}

/**
 * The run [botName] has going among the gateway's live sessions ([rows]; a row without a profile is the launch
 * profile's, [launch]), the user's first, then another bot's, then a routine's; null when none runs.
 */
fun botRunOf(botName: String, rows: Collection<LiveSession>, launch: String = Bot.DEFAULT): BotRun? =
    rows.asSequence()
        .filter { it.status.running && (it.profile ?: launch) == botName }
        .map { BotRun(botRunForSource(it.source), it.title.trim().takeIf(String::isNotEmpty)) }
        .minByOrNull { it.forWhom.ordinal }

private val noAttention = MutableStateFlow(LiveAttention())

/** [botName]'s run while [active] (the roster shows it working), from the gateway's live sessions; null otherwise. */
@Composable
fun rememberBotRun(botName: String, active: Boolean): BotRun? {
    val attention = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<AttentionTracker>() }.getOrNull() }
    val live by (attention?.liveAttention ?: noAttention).collectAsState()
    if (!active) return null
    return remember(live.sessions, botName) { botRunOf(botName, live.sessions.rows.values) }
}

/** The roster line for [run]: "Working for you", "Working for another bot", "Routine: <its name>". */
@Composable
fun botRunLine(run: BotRun): String = when (run.forWhom) {
    BotRunFor.User -> stringResource(Res.string.port4_chatnav4_run_user)
    BotRunFor.Bot -> stringResource(Res.string.port4_chatnav4_run_bot)
    BotRunFor.Routine -> run.title?.let { stringResource(Res.string.port4_chatnav4_run_routine_named, it) } ?: stringResource(Res.string.port4_chatnav4_run_routine)
}

/** The ink of [run]'s mark and line: the accent for the user, green for another bot, violet for a routine. */
@Composable
fun botRunInk(run: BotRun): Color {
    if (run.forWhom == BotRunFor.User) return Theme[colors][accentText]
    val night = Theme[colors][background].luminance() < 0.5f
    val tint = Theme[colors][if (run.forWhom == BotRunFor.Bot) tintMint else tintLilac]
    return tintedIconColors(tint, night, Theme[colors][text], Theme[colors][surface2]).second
}
