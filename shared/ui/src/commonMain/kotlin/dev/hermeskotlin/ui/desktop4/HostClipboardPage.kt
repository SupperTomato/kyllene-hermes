package dev.hermeskotlin.ui.desktop4

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Plug
import com.composeunstyled.UnstyledIcon
import dev.hermeskotlin.designsystem.dangerSoft
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.successSoft
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MonitorDown
import com.composables.icons.lucide.MonitorUp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.desktop4.HOST_CLIPBOARD_SEND_MAX
import dev.hermeskotlin.core.desktop4.HostClipboard
import dev.hermeskotlin.core.desktop4.HostClipboardDirection
import dev.hermeskotlin.core.desktop4.HostClipboardException
import dev.hermeskotlin.core.desktop4.HostClipboardFailure
import dev.hermeskotlin.core.desktop4.HostClipboardWays
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.sensitiveTextClipEntry
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.InfoRow
import dev.hermeskotlin.ui.settings.LunaGroup
import dev.hermeskotlin.ui.terminal.terminalClipText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import dev.hermeskotlin.designsystem.text as textColor

/** The last text moved either way, kept in memory only (never on disk), until Luna closes. */
internal data class HostClipboardLast(val direction: HostClipboardDirection, val text: String)

internal object HostClipboardMemory {
    val last = MutableStateFlow<HostClipboardLast?>(null)
}

/** What the last tap came to: done ([count] characters), or why not. */
internal sealed interface HostClipboardNotice {
    data class Done(val direction: HostClipboardDirection, val count: Int) : HostClipboardNotice
    data class Failed(val kind: HostClipboardFailure, val detail: String) : HostClipboardNotice
}

/**
 * The gateway PC's clipboard: To the gateway PC puts this device's clipboard text there, From the gateway PC brings its
 * clipboard text here, each only on a tap. Through the luna-screen plugin's clipboard routes, else over the gateway's
 * SSH way in. Adapted from csakos1/delve-app (MIT) lib/ui/screens/clipboard_screen.dart.
 */
@Composable
internal fun HostClipboardPage(gateway: String) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val clip = remember(koin) { runCatching { koin?.getOrNull<HostClipboard>() }.getOrNull() }
    val connection = remember(koin) { runCatching { koin?.getOrNull<GatewayConnection>() }.getOrNull() }
    val url = remember(gateway) { GatewayUrl.parseOrNull(gateway) }
    val state = connection?.state?.collectAsState()?.value
    val connected = (state as? ConnectionState.Connected)?.gateway ?: url
    val ways by produceState<HostClipboardWays?>(null, clip, connected) {
        value = if (clip == null || connected == null) HostClipboardWays(plugin = false, ssh = false)
        else runCatching { clip.ways(gateway, connected) }.getOrDefault(HostClipboardWays(plugin = false, ssh = false))
    }
    val sshHost by produceState<String?>(null, clip) { value = clip?.sshFor(gateway)?.let { "${it.user}@${it.host}" } }
    val last by HostClipboardMemory.last.collectAsState()
    var busy by remember { mutableStateOf<HostClipboardDirection?>(null) }
    var notice by remember { mutableStateOf<HostClipboardNotice?>(null) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    fun go(direction: HostClipboardDirection) {
        val api = clip ?: return
        val target = connected ?: return
        if (busy != null) return
        busy = direction
        scope.launch {
            notice = try {
                val text = if (direction == HostClipboardDirection.ToDesktop) {
                    val mine = terminalClipText(clipboard.getClipEntry()).orEmpty()
                    api.send(gateway, target, mine)
                    mine
                } else {
                    val (got, _) = api.fetch(gateway, target)
                    // Marked sensitive: the PC's clipboard may hold a password, which then stays out of the clipboard's previews.
                    clipboard.setClipEntry(sensitiveTextClipEntry(got))
                    got
                }
                HostClipboardMemory.last.value = HostClipboardLast(direction, text)
                HostClipboardNotice.Done(direction, text.length)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HostClipboardException) {
                HostClipboardNotice.Failed(e.kind, e.detail)
            } catch (e: Exception) {
                HostClipboardNotice.Failed(HostClipboardFailure.Failed, e.message.orEmpty())
            } finally {
                busy = null
            }
        }
    }

    Desktop4Scaffold(stringResource(Res.string.d4_clip_page_title), subtitle = stringResource(Res.string.d4_section)) {
        HostClipboardView(ways, sshHost, busy, notice, last, onTo = { go(HostClipboardDirection.ToDesktop) }, onFrom = { go(HostClipboardDirection.FromDesktop) })
    }
}

/** The page's rows, drawn from plain data (also for the snapshots). */
@Composable
internal fun HostClipboardView(
    ways: HostClipboardWays?,
    sshHost: String?,
    busy: HostClipboardDirection?,
    notice: HostClipboardNotice?,
    last: HostClipboardLast?,
    onTo: () -> Unit,
    onFrom: () -> Unit,
) {
    val none = ways != null && !ways.plugin && !ways.ssh
    Text(stringResource(Res.string.d4_clip_intro), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.padding(horizontal = 6.dp))
    LunaGroup(null) {
        InfoRow(
            stringResource(Res.string.d4_clip_way),
            when {
                ways == null -> stringResource(Res.string.d4_clip_way_checking)
                ways.plugin -> stringResource(Res.string.d4_clip_way_plugin)
                ways.ssh -> stringResource(Res.string.d4_clip_way_ssh, sshHost.orEmpty())
                else -> stringResource(Res.string.d4_clip_way_none)
            },
        )
        // No way in yet: the two ways to set one up, each on its own line.
        if (none) HostClipboardNeeds()
        Divider()
        // One above the other: each label whole in every language, at phone width and on the cover screen.
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                stringResource(Res.string.d4_clip_to),
                onClick = onTo,
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = Lucide.MonitorUp,
                enabled = ways != null && !none && busy == null,
                loading = busy == HostClipboardDirection.ToDesktop,
            )
            Button(
                stringResource(Res.string.d4_clip_from),
                onClick = onFrom,
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Secondary,
                leadingIcon = Lucide.MonitorDown,
                enabled = ways != null && !none && busy == null,
                loading = busy == HostClipboardDirection.FromDesktop,
            )
        }
        if (notice != null) {
            val (words, ok) = when (notice) {
                is HostClipboardNotice.Done -> stringResource(
                    if (notice.direction == HostClipboardDirection.ToDesktop) Res.string.d4_clip_sent else Res.string.d4_clip_got,
                    notice.count,
                ) to true
                is HostClipboardNotice.Failed -> hostClipboardFailureText(notice.kind, notice.detail) to false
            }
            // Done or not, said by an icon and a tint as well as the colour, in the text colour for contrast.
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                    .background(Theme[colors][if (ok) successSoft else dangerSoft], RoundedCornerShape(Theme[radii][radiusMedium]))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                UnstyledIcon(
                    if (ok) Lucide.CircleCheck else Lucide.CircleAlert,
                    contentDescription = null,
                    tint = Theme[colors][if (ok) success else danger],
                    modifier = Modifier.padding(top = 1.dp).size(16.dp),
                )
                Text(words, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][textColor])
            }
        }
    }
    if (last != null) {
        LunaGroup(stringResource(if (last.direction == HostClipboardDirection.ToDesktop) Res.string.d4_clip_last_to else Res.string.d4_clip_last_from)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(last.text.take(600) + if (last.text.length > 600) "…" else "", style = Theme[typography][code], color = Theme[colors][textColor], maxLines = 12)
                Text(stringResource(Res.string.d4_clip_kept), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            }
        }
    }
}

/** What a way in to the gateway PC's clipboard needs: the plugin, or SSH. */
@Composable
private fun HostClipboardNeeds() {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.d4_clip_need_title), style = Theme[typography][label], color = Theme[colors][textColor])
        HostClipboardNeed(Lucide.Plug, stringResource(Res.string.d4_clip_need_plugin))
        HostClipboardNeed(Lucide.KeyRound, stringResource(Res.string.d4_clip_need_ssh))
    }
}

@Composable
private fun HostClipboardNeed(icon: androidx.compose.ui.graphics.vector.ImageVector, words: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.padding(top = 2.dp).size(15.dp))
        Text(words, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
    }
}

@Composable
private fun hostClipboardFailureText(kind: HostClipboardFailure, detail: String): String {
    val res: StringResource = when (kind) {
        HostClipboardFailure.NoWay -> Res.string.d4_clip_fail_noway
        HostClipboardFailure.PhoneEmpty -> Res.string.d4_clip_fail_phone_empty
        HostClipboardFailure.TooLarge -> return stringResource(Res.string.d4_clip_fail_too_large, detail.toIntOrNull()?.toString() ?: (HOST_CLIPBOARD_SEND_MAX / 1024).toString())
        HostClipboardFailure.Unreachable -> Res.string.d4_clip_fail_unreachable
        HostClipboardFailure.NoSession -> Res.string.d4_clip_fail_no_session
        HostClipboardFailure.NoTool -> Res.string.d4_clip_fail_no_tool
        HostClipboardFailure.DesktopEmpty -> Res.string.d4_clip_fail_desktop_empty
        HostClipboardFailure.NotText -> Res.string.d4_clip_fail_not_text
        HostClipboardFailure.Failed -> Res.string.d4_clip_fail_failed
    }
    return stringResource(res)
}
