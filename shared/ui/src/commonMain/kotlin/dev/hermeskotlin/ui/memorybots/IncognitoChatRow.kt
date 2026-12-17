package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.memorybots.IncognitoChats
import dev.hermeskotlin.core.memorybots.IncognitoMarkResult
import dev.hermeskotlin.core.memorybots.MemoryGuardApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Incognito chats, built on chats3's temporary chats (deleted from the gateway and this device once left): on a new
 * chat marked temporary, a second switch also keeps the agent's memory out of it, through the memory guard plugin's
 * mark on the chat (Petasos's incognito, reimplemented). Without the plugin the switch is off and says what's missing.
 * The open chat's mark shows as a note, and a marked chat that's left has its mark taken off.
 */
@Composable
fun IncognitoChatRow(
    gateway: GatewayUrl,
    profile: String?,
    nonce: Long,
    /** The chat is new, empty and not a bot's: it may still be marked. */
    newChat: Boolean,
    /** chats3's temporary switch is on for this new chat. */
    temporaryArmed: Boolean,
    openSessionId: String?,
) {
    val chats = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<IncognitoChats>() }.getOrNull() } ?: return
    val guard = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<MemoryGuardApi>() }.getOrNull() } ?: return
    val armed by chats.armed.collectAsState()
    val marked by chats.marked.collectAsState()
    // Whether the gateway has the plugin, asked once a temporary chat is being started.
    var pluginThere by remember(gateway, profile) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(gateway, profile, temporaryArmed) {
        if (temporaryArmed && newChat && pluginThere == null) {
            val r = guard.status(gateway, profile)
            pluginThere = r is ApiResult.Success || !MemoryGuardApi.missing(r)
        }
    }
    // Turning temporary off turns incognito off with it.
    LaunchedEffect(temporaryArmed) { if (!temporaryArmed && openSessionId == null && armed == nonce) chats.arm(nonce, false) }
    // The armed chat got its stored session: mark it on the gateway.
    LaunchedEffect(openSessionId, armed) {
        val id = openSessionId ?: return@LaunchedEffect
        if (armed == nonce) chats.adopt(nonce, gateway, profile, id)
    }
    // Leaving a marked chat takes its mark off.
    var lastOpen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(openSessionId) {
        val before = lastOpen
        lastOpen = openSessionId
        if (before != null && before != openSessionId) chats.leave(gateway, profile, before)
    }
    val result = openSessionId?.let { marked[gateway.value + "\u0001" + it] }
    when {
        newChat && temporaryArmed && openSessionId == null -> {
            val available = pluginThere != false
            val on = armed == nonce
            Row(
                Modifier.fillMaxWidth().alpha(if (available) 1f else 0.6f)
                    .clickable(enabled = available) { chats.arm(nonce, !on) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UnstyledIcon(Lucide.EyeOff, contentDescription = null, tint = Theme[colors][if (on) accent else textMuted], modifier = Modifier.size(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.mbots_incognito_toggle), style = Theme[typography][bodySmall], color = Theme[colors][text])
                    Text(
                        if (available) stringResource(Res.string.mbots_incognito_explained) else stringResource(Res.string.mbots_incognito_no_plugin, MemoryGuardApi.PLUGIN),
                        style = Theme[typography][caption],
                        color = Theme[colors][textSecondary],
                    )
                }
                Switch(on && available)
            }
        }
        result == IncognitoMarkResult.Marked -> Note(stringResource(Res.string.mbots_incognito_banner))
        result == IncognitoMarkResult.NoPlugin -> Note(stringResource(Res.string.mbots_incognito_no_plugin, MemoryGuardApi.PLUGIN))
        result == IncognitoMarkResult.Failed -> Note(stringResource(Res.string.mbots_incognito_failed))
    }
}

@Composable
private fun Note(words: String) {
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][surface2]).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.EyeOff, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(14.dp))
        Text(words, style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
    }
}
