package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.QrCode
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.connect.ConnectQrCode
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › Account: a setup QR code for the gateway in use, for another device to scan (a phone's camera opens it in
 * Luna, which fills in the address and asks before it connects). It carries the address, the address on the
 * gateway's own network and its name; the session token only when this device signs in with one and the switch says so.
 */
@Composable
internal fun ConnectPairRow(gateway: SavedGateway?) {
    if (gateway == null) return
    var open by remember { mutableStateOf(false) }
    Divider()
    NavRow(
        title = stringResource(Res.string.port2_pair_title),
        detail = stringResource(Res.string.port2_pair_detail),
        icon = Lucide.QrCode,
        onClick = { open = true },
    )
    ConnectPairDialog(gateway, visible = open, onDismiss = { open = false })
}

@Composable
private fun ConnectPairDialog(gateway: SavedGateway, visible: Boolean, onDismiss: () -> Unit) {
    var token by remember(gateway.url) { mutableStateOf<String?>(null) }
    var withToken by remember(gateway.url) { mutableStateOf(false) }
    LaunchedEffect(gateway.url, visible) {
        if (!visible) return@LaunchedEffect
        token = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<AuthApi>()?.sessionToken(gateway.gatewayUrl) }.getOrNull()
    }
    val link = ConnectLink(
        url = gateway.url,
        localUrl = gateway.localUrl,
        name = gateway.name,
        sessionToken = token?.takeIf { withToken },
    ).toUri()
    ConnectPairView(link, gateway.label, token != null, withToken, visible, onDismiss, onIncludeToken = { withToken = it })
}

@Composable
internal fun ConnectPairView(
    link: String,
    gatewayLabel: String,
    tokenAvailable: Boolean,
    includeToken: Boolean,
    visible: Boolean,
    onDismiss: () -> Unit,
    onIncludeToken: (Boolean) -> Unit,
) {
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.port2_pair_title),
        actions = { Button(text = stringResource(Res.string.port2_common_close), onClick = onDismiss) },
    ) {
        ConnectPairContent(link, gatewayLabel, tokenAvailable, includeToken, onIncludeToken, Modifier.weight(1f, fill = false))
    }
}

@Composable
private fun ConnectPairContent(
    link: String,
    gatewayLabel: String,
    tokenAvailable: Boolean,
    includeToken: Boolean,
    onIncludeToken: (Boolean) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.fillMaxWidth().verticalScrollWithBar(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(Res.string.port2_pair_scan_hint), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        Surface(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ConnectQrCode(link, stringResource(Res.string.port2_pair_qr_description, gatewayLabel), Modifier.widthIn(max = 260.dp).fillMaxWidth())
                Text(gatewayLabel, style = Theme[typography][body], color = Theme[colors][text], textAlign = TextAlign.Center)
            }
        }
        if (tokenAvailable) {
            Surface(Modifier.fillMaxWidth()) {
                Column {
                    SwitchRow(
                        title = stringResource(Res.string.port2_pair_with_token),
                        detail = null,
                        checked = includeToken,
                        onCheckedChange = onIncludeToken,
                    )
                    Text(
                        stringResource(Res.string.port2_pair_with_token_detail),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textSecondary],
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    )
                }
            }
        }
    }
}
