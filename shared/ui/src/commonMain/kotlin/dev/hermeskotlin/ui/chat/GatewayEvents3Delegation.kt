package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * In the processes sheet: the gateway's subagent limits (`delegation.status`) and a switch that holds back NEW subagents
 * gateway-wide (`delegation.pause`); the running ones carry on. The switch asks first and says what it changes. Read while
 * the sheet is open; nothing on a gateway without the methods, nor without the app's chat host (a preview).
 */
@Composable
internal fun GevDelegationControls() {
    val host = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ChatHost>() }.getOrNull() } ?: return
    val session by host.session.collectAsState()
    val chat = session ?: return
    var status by remember(chat) { mutableStateOf<GevDelegationStatus?>(null) }
    var unsupported by remember(chat) { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(chat) {
        while (true) {
            val read = chat.gevDelegationStatus()
            if (read == null && status == null) {
                unsupported = true
                return@LaunchedEffect
            }
            if (read != null) status = read
            delay(GEV_DELEGATION_READ_MS)
        }
    }
    if (unsupported) return
    val now = status ?: return
    Column(
        Modifier.fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = !busy, role = Role.Switch) { asking = !now.paused }
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Res.string.gev_delegation_pause), style = Theme[typography][body], color = Theme[colors][textColor])
                Text(
                    if (now.paused) stringResource(Res.string.gev_delegation_paused_detail)
                    else stringResource(Res.string.gev_delegation_limits, now.maxConcurrentChildren ?: 0, now.maxSpawnDepth ?: 0, now.active.size),
                    style = Theme[typography][bodySmall],
                    color = if (now.paused) Theme[colors][warning] else Theme[colors][textTertiary],
                )
                failure?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
            }
            Switch(checked = now.paused)
        }
    }
    val pausing = asking
    Dialog(
        visible = pausing != null,
        onDismissRequest = { asking = null },
        title = stringResource(if (pausing == true) Res.string.gev_delegation_pause_ask else Res.string.gev_delegation_resume_ask),
        message = stringResource(if (pausing == true) Res.string.gev_delegation_pause_ask_detail else Res.string.gev_delegation_resume_ask_detail),
        actions = {
            Button(stringResource(Res.string.gev_cancel), onClick = { asking = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(if (pausing == true) Res.string.gev_delegation_pause_confirm else Res.string.gev_delegation_resume_confirm),
                onClick = {
                    val target = pausing ?: return@Button
                    asking = null
                    busy = true
                    scope.launch {
                        failure = try {
                            val paused = chat.gevSetDelegationPaused(target)
                            status = status?.copy(paused = paused)
                            null
                        } catch (e: IllegalStateException) {
                            e.message
                        } finally {
                            busy = false
                        }
                    }
                },
                variant = if (pausing == true) ButtonVariant.Danger else ButtonVariant.Primary,
                size = ButtonSize.Small,
            )
        },
    )
}

private const val GEV_DELEGATION_READ_MS = 4_000L
