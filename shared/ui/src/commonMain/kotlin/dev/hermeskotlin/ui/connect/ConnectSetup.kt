package dev.hermeskotlin.ui.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.QrCode
import com.composables.icons.lucide.Radar
import com.composables.icons.lucide.Server
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.gateway.LanGateway
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Reads a QR code with the camera, where the app has a scanner (the Android app's `full` build sets one: Google's code
 * scanner, which needs no camera permission). Null elsewhere: the F-Droid build, where the phone's own camera app opens
 * a setup link instead, and the desktop, which shows the codes rather than reading them.
 */
object ConnectQrScanners {
    /** Returns the text the code holds, or null when nothing was scanned. */
    var scanner: (suspend () -> String?)? = null
}

/** What the "Search this network" button found, or is finding. */
sealed interface LanSearchUi {
    data object Idle : LanSearchUi
    data object Searching : LanSearchUi
    data class Found(val gateways: List<LanGateway>) : LanSearchUi
}

/**
 * Under the address: where it came from when a setup link filled it, then Scan a QR code (where the app can) and Search
 * this network, with the gateways the search found to pick from.
 */
@Composable
internal fun ConnectSetupHelpers(
    link: ConnectLink?,
    lan: LanSearchUi,
    onScanned: (String) -> Unit,
    onSearch: () -> Unit,
    onPick: (LanGateway) -> Unit,
    scanner: (suspend () -> String?)? = ConnectQrScanners.scanner,
) {
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (link != null) LinkCard(link)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (scanner != null) {
                Button(
                    text = stringResource(Res.string.port2_connect_scan),
                    onClick = { scope.launch { scanner()?.let(onScanned) } },
                    variant = ButtonVariant.Secondary,
                    leadingIcon = Lucide.QrCode,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                text = stringResource(Res.string.port2_connect_search),
                onClick = onSearch,
                loading = lan == LanSearchUi.Searching,
                enabled = lan != LanSearchUi.Searching,
                variant = ButtonVariant.Secondary,
                leadingIcon = Lucide.Radar,
                modifier = Modifier.weight(1f),
            )
        }
        if (lan is LanSearchUi.Found) {
            if (lan.gateways.isEmpty()) {
                Text(
                    stringResource(Res.string.port2_connect_search_none),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    lan.gateways.forEach { gateway -> FoundGateway(gateway) { onPick(gateway) } }
                }
            }
        }
    }
}

@Composable
private fun LinkCard(link: ConnectLink) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][accentSoft], shape).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Link, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(Res.string.port2_connect_from_link, link.name ?: link.url.substringAfter("://")),
                style = Theme[typography][bodySmall],
                color = Theme[colors][text],
            )
            Text(
                stringResource(if (link.sessionToken != null) Res.string.port2_connect_from_link_token else Res.string.port2_connect_from_link_check),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
            )
        }
    }
}

@Composable
private fun FoundGateway(gateway: LanGateway, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .background(Theme[colors][surface], shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Server, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(gateway.url.substringAfter("://"), style = Theme[typography][code], color = Theme[colors][text])
            Text(
                listOfNotNull(
                    gateway.version?.let { stringResource(Res.string.port2_connect_found_version, it) },
                    stringResource(if (gateway.authRequired) Res.string.port2_connect_found_sign_in else Res.string.port2_connect_found_open),
                ).joinToString(" · "),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
            )
        }
    }
}
